use artemis_math_renderer::{app, worker};
use std::io;

#[tokio::main(flavor = "current_thread")]
async fn main() -> io::Result<()> {
    if std::env::args().nth(1).as_deref() == Some("worker") {
        return worker();
    }
    if std::env::args().nth(1).as_deref() == Some("healthcheck") {
        use std::io::{Read, Write};
        let mut client = std::net::TcpStream::connect("127.0.0.1:8080")?;
        client
            .write_all(b"GET /health HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n")?;
        let mut status = [0; 12];
        client.read_exact(&mut status)?;
        return if &status == b"HTTP/1.1 200" {
            Ok(())
        } else {
            Err(io::Error::other("not ready"))
        };
    }
    artemis_math_renderer::smoke_test()?;
    let listener = tokio::net::TcpListener::bind("0.0.0.0:8080").await?;
    axum::serve(listener, app(std::env::current_exe()?)).await
}
