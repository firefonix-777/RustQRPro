use jni::JNIEnv;
use jni::objects::{JObject, JString};
use jni::sys::jboolean;
use image::ImageReader;
use rqrr::PreparedImage;
use url::Url;

/// Scan an image and return all successfully decoded QR contents.
pub fn scan_qr(path: &str) -> Result<Vec<String>, String> {
    if path.trim().is_empty() {
        return Err("Image path cannot be empty".to_string());
    }

    let image = ImageReader::open(path)
        .map_err(|e| format!("Cannot open image: {e}"))?
        .decode()
        .map_err(|e| format!("Cannot decode image: {e}"))?
        .to_luma8();

    let mut prepared = PreparedImage::prepare(image);
    let grids = prepared.detect_grids();

    let mut results = Vec::new();

    for grid in grids {
        if let Ok((_metadata, content)) = grid.decode() {
            if !results.contains(&content) {
                results.push(content);
            }
        }
    }

    Ok(results)
}

/// Accept only absolute HTTP/HTTPS URLs without embedded credentials.
pub fn validate_url(input: &str) -> bool {
    let input = input.trim();

    if input.is_empty() {
        return false;
    }

    match Url::parse(input) {
        Ok(parsed) => {
            matches!(parsed.scheme(), "http" | "https")
                && parsed.host_str().is_some()
                && parsed.username().is_empty()
                && parsed.password().is_none()
        }
        Err(_) => false,
    }
}
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_rustqrpro_MainActivity_nativeValidateUrl(
    mut env: JNIEnv,
    _this: JObject,
    input: JString,
) -> jboolean {
    let input: String = match env.get_string(&input) {
        Ok(value) => value.into(),
        Err(_) => return 0,
    };

    if validate_url(&input) {
        1
    } else {
        0
    }
}

#[cfg(test)]
mod tests {
    use super::validate_url;

    #[test]
    fn accepts_https() {
        assert!(validate_url("https://example.com"));
    }

    #[test]
    fn accepts_http() {
        assert!(validate_url("http://example.com"));
    }

    #[test]
    fn rejects_javascript() {
        assert!(!validate_url("javascript:alert(1)"));
    }

    #[test]
    fn rejects_data() {
        assert!(!validate_url("data:text/html,test"));
    }

    #[test]
    fn rejects_file() {
        assert!(!validate_url("file:///etc/passwd"));
    }

    #[test]
    fn rejects_relative_urls() {
        assert!(!validate_url("example.com"));
    }

    #[test]
    fn rejects_empty_input() {
        assert!(!validate_url(""));
    }

    #[test]
    fn rejects_embedded_credentials() {
        assert!(!validate_url("https://user:pass@example.com"));
    }

    #[test]
    fn rejects_invalid_urls() {
        assert!(!validate_url("https://"));
    }
}

