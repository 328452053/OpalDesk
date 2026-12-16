//! DWM title-band extension for the main cast window. Leave system decorations,
//! resizing and caption buttons under Windows ownership.
use serde::Serialize;

#[derive(Debug, Clone, Copy, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct CastTitlebarMetrics {
    pub height: u32,
    pub caption_inset: u32,
}

#[tauri::command]
pub async fn set_cast_titlebar(
    window: tauri::WebviewWindow,
    enabled: bool,
) -> Result<Option<CastTitlebarMetrics>, String> {
    if window.label() != "main" {
        return Ok(None);
    }
    #[cfg(target_os = "windows")]
    {
        let (send, receive) = tokio::sync::oneshot::channel();
        let owner = window.clone();
        window.run_on_main_thread(move || {
            let _ = send.send(win32::configure(&owner, enabled));
        }).map_err(|error| error.to_string())?;
        receive.await.map_err(|error| error.to_string())?
    }
    #[cfg(not(target_os = "windows"))]
    {
        let _ = enabled;
        Ok(None)
    }
}

#[cfg(any(test, target_os = "windows"))]
fn drag_hit(x: i32, y: i32, width: i32, height: i32, left_controls: i32, caption: i32) -> bool {
    y >= 0 && y < height && x >= left_controls && x < width.saturating_sub(caption)
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn drag_only_in_blank_native_title_region() {
        assert!(drag_hit(300, 20, 800, 34, 190, 145));
        assert!(!drag_hit(180, 20, 800, 34, 190, 145));
        assert!(!drag_hit(700, 20, 800, 34, 190, 145));
        assert!(!drag_hit(350, 38, 800, 34, 190, 145));
        assert!(!drag_hit(200, 20, 300, 34, 190, 145));
    }
}

#[cfg(target_os = "windows")]
mod win32;
