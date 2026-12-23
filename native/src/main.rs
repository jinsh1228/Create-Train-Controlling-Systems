mod protocol;
mod images;
mod renderer;

use std::io::{self, BufReader, BufWriter, Write};

fn main() -> io::Result<()> {
    let mut input = BufReader::new(io::stdin().lock());
    let mut output = BufWriter::new(io::stdout().lock());
    let mut renderer = renderer::Renderer::default();
    output.write_all(b"TLCD\x00\x00\x00\x07")?;
    output.flush()?;
    while let Some(request) = protocol::read_request(&mut input)? {
        match renderer.handle(request) {
            Ok(pixels) => protocol::write_response(&mut output, 0, &pixels)?,
            Err(error) => protocol::write_response(&mut output, 1, error.as_bytes())?,
        }
    }
    Ok(())
}
