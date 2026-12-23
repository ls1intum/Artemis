use artemis_math_renderer::app;
use axum::{
    body::{Body, to_bytes},
    http::{Request, StatusCode},
};
use serde_json::{Value, json};
use tower::ServiceExt;

async fn batch(items: Value) -> (StatusCode, Value) {
    let res = app(env!("CARGO_BIN_EXE_artemis-math-renderer").into())
        .oneshot(
            Request::post("/v1/render")
                .header("Content-Type", "application/json")
                .body(Body::from(
                    json!({"theme":"light","items":items}).to_string(),
                ))
                .unwrap(),
        )
        .await
        .unwrap();
    let status = res.status();
    let body = to_bytes(res.into_body(), 4 * 1024 * 1024).await.unwrap();
    (status, serde_json::from_slice(&body).unwrap_or_default())
}
#[tokio::test]
async fn batch_keeps_valid_siblings() {
    let (status, response) = batch(json!([
    {"id":2,"source":r"\frac{1}{2}","display":false},
    {"id":0,"source":r"\unknownArtemis{x}","display":false},
    {"id":1,"source":"\\begin{aligned}\na&=b+c\\\\\nd&=e\n\\end{aligned}","display":true}
    ]))
    .await;
    assert_eq!(status, 200);
    let items = &response["items"];
    assert_eq!(items[1]["error"], "UNSUPPORTED_COMMAND");
    assert_eq!(items[2]["id"], 1);
    for i in [0, 2] {
        let svg = items[i]["svg"].as_str().unwrap();
        assert!(svg.contains("<path") && !svg.contains("<text") && !svg.contains("href="));
        assert!(items[i]["widthEm"].as_f64().unwrap() > 0.);
        assert!(items[i]["heightEm"].as_f64().unwrap() > items[i]["depthEm"].as_f64().unwrap());
    }
}
#[tokio::test]
async fn inline_and_display_have_distinct_metrics() {
    let (_,res)=batch(json!([{"id":0,"source":r"\sum_{i=1}^{n} x_i","display":false},{"id":1,"source":r"\sum_{i=1}^{n} x_i","display":true}])).await;
    assert_ne!(res["items"][0]["heightEm"], res["items"][1]["heightEm"]);
}
#[tokio::test]
async fn rejects_duplicate_ids() {
    let item = json!({"id":1,"source":"x","display":false});
    assert_eq!(batch(json!([item, item])).await.0, 400);
}

#[tokio::test]
async fn limits_and_malformed_input_are_local() {
    let (_, response) = batch(json!([
        {"id":0,"source":r"\frac{1}{","display":false},
        {"id":1,"source":"x".repeat(8193),"display":false},
        {"id":2,"source":r"\text{Für } x \in \mathbb{R}","display":false}
    ]))
    .await;
    assert_eq!(response["items"][0]["error"], "INVALID_FORMULA");
    assert_eq!(response["items"][1]["error"], "LIMIT");
    assert!(response["items"][2]["svg"].is_string());
    assert_eq!(
        batch(json!([{"id":0,"source":"a".repeat(1024*1024),"display":true}]))
            .await
            .0,
        413
    );
}

#[tokio::test]
async fn equation_numbers_are_separated_from_the_expression() {
    let (_, response) = batch(json!([
        {"id":0,"source":r"x^2\tag{1}","display":true},
        {"id":1,"source":r"x^2(1)","display":true}
    ]))
    .await;
    let items = &response["items"];
    assert!(items[0]["widthEm"].as_f64().unwrap() > items[1]["widthEm"].as_f64().unwrap() + 1.0);
}

#[cfg(unix)]
#[tokio::test]
async fn busy_workers_reject_extra_batches_and_time_out() {
    let service = app(concat!(env!("CARGO_MANIFEST_DIR"), "/tests/stalled-worker.sh").into());
    let submit = || {
        service.clone().oneshot(
            Request::post("/v1/render")
                .header("Content-Type", "application/json")
                .body(Body::from(
                    r#"{"theme":"light","items":[{"id":0,"source":"x","display":false}]}"#,
                ))
                .unwrap(),
        )
    };
    // Poll in order so the first two requests own the slots as the third arrives.
    let queued = async {
        let start = std::time::Instant::now();
        let response = submit().await;
        assert!(start.elapsed() >= std::time::Duration::from_millis(250));
        response
    };
    let (a, b, busy) = tokio::join!(biased; submit(), submit(), queued);
    assert_eq!(busy.unwrap().status(), StatusCode::SERVICE_UNAVAILABLE);
    for expired in [a, b] {
        assert_eq!(expired.unwrap().status(), StatusCode::GATEWAY_TIMEOUT);
    }
    let health = service
        .oneshot(Request::get("/health").body(Body::empty()).unwrap())
        .await
        .unwrap();
    assert_eq!(health.status(), StatusCode::OK);
}
