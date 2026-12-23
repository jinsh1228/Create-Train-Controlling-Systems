use serde::Deserialize;
use serde_json::Value;
use std::io::{self, Read, Write};

pub const MAX_REQUEST: usize = 33_554_432;
// Default CSS size seen by screens; flexible screens open with another size of at most
// MAX_SIDE CSS px per side. Frames render at 1..=MAX_SCALE device pixels per CSS pixel,
// and never above MAX_PIXELS device pixels (512x256 at 3x).
pub const WIDTH: u32 = 512;
pub const HEIGHT: u32 = 256;
pub const MAX_SCALE: u32 = 3;
pub const MAX_SIDE: u32 = 2048;
pub const MAX_PIXELS: u32 = WIDTH * HEIGHT * MAX_SCALE * MAX_SCALE;

#[derive(Deserialize)]
#[serde(tag = "op", rename_all = "lowercase", deny_unknown_fields)]
pub enum Request {
    Open {
        key: String,
        html: String,
        data: Value,
        #[serde(default)]
        train: Value,
        clock: Value,
        #[serde(default)]
        station: Value,
        #[serde(default)]
        facility: Value,
        width: u32,
        height: u32,
        scale: u32,
    },
    Update {
        key: String,
        train: Value,
        clock: Value,
        #[serde(default)]
        station: Value,
        #[serde(default)]
        facility: Value,
        scale: u32,
    },
    Frame {
        key: String,
        scale: u32,
    },
    Close {
        key: String,
    },
}

pub fn read_request(input: &mut impl Read) -> io::Result<Option<Request>> {
    let mut length = [0; 4];
    if input.read(&mut length[..1])? == 0 {
        return Ok(None);
    }
    input.read_exact(&mut length[1..])?;
    let size = u32::from_be_bytes(length) as usize;
    if size == 0 || size > MAX_REQUEST {
        return Err(io::Error::new(
            io::ErrorKind::InvalidData,
            "invalid request size",
        ));
    }
    let mut payload = vec![0; size];
    input.read_exact(&mut payload)?;
    serde_json::from_slice(&payload)
        .map(Some)
        .map_err(|error| io::Error::new(io::ErrorKind::InvalidData, error))
}

pub fn write_response(output: &mut impl Write, status: u8, data: &[u8]) -> io::Result<()> {
    output.write_all(&[status])?;
    output.write_all(&(data.len() as u32).to_be_bytes())?;
    output.write_all(data)?;
    output.flush()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn rejects_oversized_truncated_and_unknown_requests() {
        assert!(read_request(&mut ((MAX_REQUEST + 1) as u32).to_be_bytes().as_slice()).is_err());
        assert!(read_request(&mut [0, 0].as_slice()).is_err());
        let json = br#"{"op":"shell","command":"no"}"#;
        let mut frame = (json.len() as u32).to_be_bytes().to_vec();
        frame.extend_from_slice(json);
        assert!(read_request(&mut frame.as_slice()).is_err());
        assert!(read_request(&mut [].as_slice()).unwrap().is_none());
    }
}
