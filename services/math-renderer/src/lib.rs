//! Internal batch API. Each request runs in a short-lived child so a deadline can
//! stop CPU-bound layout work. Neither diagnostics nor logs expose exam content.
mod render;
use axum::{
    Json, Router,
    extract::{DefaultBodyLimit, State, rejection::JsonRejection},
    http::{StatusCode, header},
    routing::{get, post},
};
use serde::{Deserialize, Serialize};
use std::{collections::HashSet, io, path::PathBuf, process::Stdio, sync::Arc, time::Duration};
use tokio::{io::AsyncWriteExt, process::Command, sync::Semaphore, time::timeout};

const VERSION: &str = "ratex-0.1.16+fonts.1+svg.1";
const WORKERS: usize = 2;
const QUEUE_SIZE: usize = 16;
const MAX_WAIT: Duration = Duration::from_millis(250);
const MAX_RESPONSE: usize = 4 * 1024 * 1024;

#[derive(Clone, Copy, Deserialize, Serialize)]
#[serde(rename_all = "lowercase")]
enum Theme {
    Light,
    Dark,
}

#[derive(Deserialize, Serialize)]
#[serde(deny_unknown_fields)]
struct Batch {
    theme: Theme,
    items: Vec<Formula>,
}

#[derive(Deserialize, Serialize)]
#[serde(deny_unknown_fields)]
struct Formula {
    id: u32,
    source: String,
    display: bool,
}

#[derive(Clone)]
struct Server {
    program: PathBuf,
    slots: Arc<Semaphore>,
    admission: Arc<Semaphore>,
}

/// Check parsing, layout and embedded glyphs before accepting requests.
pub fn smoke_test() -> io::Result<()> {
    let fraction = Formula {
        id: 0,
        source: r"\frac{1}{2}".into(),
        display: false,
    };
    render::formula(&fraction, Theme::Light).map_err(io::Error::other)?;
    Ok(())
}

pub fn app(program: PathBuf) -> Router {
    Router::new()
        .route(
            "/health",
            get(|| async {
                Json(serde_json::json!({"status":"ok","contract":1,"rendererVersion":VERSION}))
            }),
        )
        .route("/v1/render", post(render_batch))
        .layer(DefaultBodyLimit::max(1024 * 1024))
        .with_state(Server {
            program,
            slots: Arc::new(Semaphore::new(WORKERS)),
            admission: Arc::new(Semaphore::new(WORKERS + QUEUE_SIZE)),
        })
}

async fn render_batch(
    State(server): State<Server>,
    body: Result<Json<Batch>, JsonRejection>,
) -> Result<impl axum::response::IntoResponse, StatusCode> {
    let Json(batch) = body.map_err(|e| {
        if e.status() == StatusCode::PAYLOAD_TOO_LARGE {
            e.status()
        } else {
            StatusCode::BAD_REQUEST
        }
    })?;
    let mut ids = HashSet::new();
    if batch.items.is_empty()
        || batch.items.len() > 64
        || !batch.items.iter().all(|i| ids.insert(i.id))
    {
        return Err(StatusCode::BAD_REQUEST);
    }
    // Absorb short bursts without accumulating unbounded requests or starting more CPU jobs.
    let _admitted = server
        .admission
        .try_acquire()
        .map_err(|_| StatusCode::SERVICE_UNAVAILABLE)?;
    let _slot = timeout(MAX_WAIT, server.slots.acquire())
        .await
        .map_err(|_| StatusCode::SERVICE_UNAVAILABLE)?
        .map_err(|_| StatusCode::SERVICE_UNAVAILABLE)?;
    let input = serde_json::to_vec(&batch).map_err(|_| StatusCode::BAD_REQUEST)?;
    let output = timeout(Duration::from_secs(2), async {
        let mut child = Command::new(server.program)
            .arg("worker")
            .kill_on_drop(true)
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .stderr(Stdio::null())
            .spawn()?;
        child
            .stdin
            .take()
            .ok_or_else(|| io::Error::other("missing stdin"))?
            .write_all(&input)
            .await?;
        child.wait_with_output().await
    })
    .await
    .map_err(|_| StatusCode::GATEWAY_TIMEOUT)?
    .map_err(|_| StatusCode::SERVICE_UNAVAILABLE)?;
    if !output.status.success() || output.stdout.len() > MAX_RESPONSE {
        return Err(StatusCode::SERVICE_UNAVAILABLE);
    }
    Ok((
        [
            (header::CONTENT_TYPE, "application/json"),
            (header::CACHE_CONTROL, "no-store"),
        ],
        output.stdout,
    ))
}

/// Read one validated batch. Reserve room for all error records before adding SVGs.
pub fn worker() -> io::Result<()> {
    let batch: Batch = serde_json::from_reader(io::stdin().lock())?;
    let mut output = format!("{{\"rendererVersion\":\"{VERSION}\",\"items\":[");
    for (index, item) in batch.items.iter().enumerate() {
        if index > 0 {
            output.push(',');
        }
        let result = render::formula(item, batch.theme).and_then(|image| {
            let record = serde_json::to_string(&image).map_err(|_| "INVALID_FORMULA")?;
            if output.len() + record.len() > MAX_RESPONSE - 8192 {
                Err("LIMIT")
            } else {
                Ok(record)
            }
        });
        match result {
            Ok(record) => output.push_str(&record),
            Err(error) => output.push_str(&format!("{{\"id\":{},\"error\":\"{error}\"}}", item.id)),
        }
    }
    output.push_str("]}");
    io::Write::write_all(&mut io::stdout().lock(), output.as_bytes())
}
