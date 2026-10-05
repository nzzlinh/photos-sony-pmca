# STGUploader — Front-End Technical Handover Specification
**Target Hardware:** Sony Alpha a6000 (ILCE-6000)  
**Target Environment:** PlayMemories Camera Apps (PMCA) / Android 2.3.7 Gingerbread WebView  
**Primary Input:** 5-Way Hardware D-Pad + Dedicated Physical Function Keys (`Menu`, `Fn`, `C1`)

---

## 1. Executive Summary & Hardware Constraints

This specification defines the UI/UX architecture and front-end implementation requirements for **STGUploader**. The application runs on the camera's internal system board (ARM Cortex-A9 CPU) driving an LCD screen with specific rendering limitations.

### Hardware Parameters
| Parameter | Specification | Front-End Impact |
| :--- | :--- | :--- |
| **Viewport Size** | `854px × 480px` (FWVGA) | Rigid 16:9 fixed ratio; all layouts must fit without layout shift. |
| **Pixel Density** | ~316 DPI (3.0" LCD) | Requires large text (`>= 16px` titles), high contrast, and crisp borders. |
| **Touch Input** | **None** | 100% of interaction depends on spatial focus management via D-Pad. |
| **Rendering Engine** | Android 2.3.7 WebKit | Requires low DOM node counts, zero inline SVG animations, and lean CSS. |

---

## 2. Global Design System & UI Tokens

### 2.1 Color Palette
* **Sony Alpha Focus Highlight:** `#FFD600` (Electric Sony Yellow - Used exclusively for active focus borders and primary status badges)
* **Focus Overlay Tint:** `rgba(255, 214, 0, 0.12)`
* **Frosted Glass Panel BG:** `rgba(18, 18, 20, 0.65)` with `-webkit-backdrop-filter: blur(14px)`
* **Frosted Glass Button BG:** `rgba(22, 24, 32, 0.55)` with `-webkit-backdrop-filter: blur(14px)`
* **Text Colors:** Primary `#FFFFFF`, Secondary `#9CA3AF`, Active Accent `#4ADE80` (Green)
* **Background Layer:** Viewfinder photograph / camera preview feed with radial dark vignette overlay.

### 2.2 Dynamic Focus Engine Rules
1. **No Static Button Borders:** All UI buttons and card components must have `border: none` in their un-focused state to allow glassmorphism transparency to blend into the background.
2. **Focus Ring Indication:** When an element gains focus via D-Pad, apply:
   ```css
   .focused {
       border: 3px solid #FFD600 !important;
       background-color: rgba(255, 214, 0, 0.12) !important;
       outline: none;
   }
   ```
3. **Scroll Placement:** When an off-screen or partially visible item gains focus, call `.scrollIntoView({ behavior: 'auto', block: 'nearest' })`. (Avoid smooth scrolling animation to save CPU frame rate).

---

## 3. Screen States & Application Flow

```
                     [MAIN MENU SCREEN]
                             │
         ┌───────────────────┼───────────────────┐
         ▼                   ▼                   ▼
 [QUICK SYNC NEW]    [MANUAL GALLERY]    [SETTINGS PANEL]
         │                   │                   │
         └─────────┬─────────┘                   │
                   ▼                             │
          [CONNECTING SCREEN]                    │
         (Wi-Fi / Cloud Ping)                    │
                   │                             │
                   ▼                             │
          [UPLOADING SCREEN]                     │
          (Progress Tracker)                     │
                   │                             │
                   └───────────┬─────────────────┘
                               ▼
                        [MAIN MENU]
```

---

## 4. Screen Component Specifications

### 4.1 System Status Bar (Persistent Top Overlay)
* **Height:** `28px` (`h-7`)
* **Background:** Solid black `#000000` with bottom border `1px solid #1F2937`.
* **Left Segment:** Branding text `STG-SYNC` (`#FFD600`, bold) + Free SD Space (`SD: XX.X GB FREE`).
* **Right Segment:** Wi-Fi Connection indicator + Battery Percentage (`🔋 82%`) + System Time (`HH:MM`).

### 4.2 Screen 1: Main Menu (`#screen-menu`)
* **Layout:** 2x2 grid of glassmorphic action buttons.
* **Button Elements:**
  1. `quick-sync-unuploaded` — Title: **Smart Sync New (N)** | Subtext: Auto-upload unuploaded photos.
  2. `nav-gallery` — Title: **Manual Selector** | Subtext: Browse grid & pick manually.
  3. `nav-settings` — Title: **Upload Settings** | Subtext: Wi-Fi, RAW/JPG, Destination.
  4. `exit-app` — Title: **Exit to Camera** | Subtext: Return to Shooting Mode.
* **Footer Strip:** Displays total photos on SD, count of unuploaded photos, and count of synced photos.

### 4.3 Screen 2: Network Handshake HUD (`#screen-connecting`)
* **Purpose:** Blocks upload workflow until Wi-Fi association and target server connection are confirmed.
* **Layout:** Centered glass card (`max-w-md`).
* **UI Elements:**
  * Title: **Connecting** (`text-2xl font-bold text-white`)
  * Status Text Line: `#connecting-status-detail` (`text-sm font-mono text-yellow-400`) — Minimal text updates:
    - `"Connecting to Wi-Fi..."`
    - `"Authenticating network..."`
    - `"Connecting to cloud target..."`
    - `"Ready to upload!"`
  * Progress Bar: `#connecting-progress-bar` (`bg-yellow-400 h-full`)
  * Action: `[MENU] Cancel Connection` button (`data-action="cancel-connection"`).

### 4.4 Screen 3: Photo Gallery Grid (`#screen-gallery`)
* **Header Bar:** Displays current view mode status (`SHOW ALL` vs `NEW ONLY`) and selection count (`Selected: X / Y`).
* **Grid Layout:** Fixed **4 Columns × 3 Rows** visible viewport (`gap-2`).
* **Thumbnail Cards:**
  * Aspect ratio: `4:3`.
  * Background: Semi-transparent dynamic hue tint (`hsla(hue, 25%, 15%, 0.6)`).
  * Top Badge: Extension indicator (`JPG` or `ARW`).
  * Sync Indicator: Green border + `SYNCED` badge if uploaded; yellow dot if new.
* **Hardware HUD Footer:** 
  * `[MENU]` -> Return to Menu
  * `[Fn]` -> Auto-Select All Unuploaded Photos (`fn-select-unuploaded`)
  * `[C1]` -> Toggle Filter Mode (`toggle-filter`)
  * `[OK]` -> Trigger Upload Sequence (`start-upload`)

### 4.5 Screen 4: Uploading Progress HUD (`#screen-uploading`)
* **Layout:** Centered glass modal (`max-w-lg`).
* **UI Elements:**
  * Network Speed: `#upload-speed` (`1.8 MB/s`)
  * Active File Name: `#upload-filename` (`DSC01004.ARW`)
  * Batch Status: `#upload-status-text` (`Sending photo X of Y...`)
  * Progress Bar: `#upload-progress-bar` (Gradient fill: `#2563EB` to `#10B981`)
  * Telemetry Text: Transferred MB count (`transferred-bytes`) & Estimated Remaining Time (`remaining-time`).
  * Abort Button: `[MENU] Cancel Upload` (`data-action="cancel-upload"`).

### 4.6 Screen 5: Settings Panel (`#screen-settings`)
* **Layout:** Vertical stack of 3 full-width focusable list tiles.
* **Options:**
  1. **Upload RAW Files (.ARW):** Toggle `[OFF]` / `[ON]`.
  2. **Wi-Fi Keep-Alive:** Toggle `[ENABLED]` / `[DISABLED]`.
  3. **Cloud Service Provider:** Target indicator `[RCLONE]`.

---

## 5. Keyboard & Hardware D-Pad Controller Specification

The front-end JavaScript engine must register a global `keydown` event listener to translate standard web keycodes and camera Android key events into matrix spatial movement.

### 5.1 Key Mapping Table
| Physical Hardware Button | Keyboard Equivalent | Web KeyCode / Event Key | Handled Action |
| :--- | :--- | :--- | :--- |
| **D-Pad Up** | Arrow Up | `'ArrowUp'` | Navigate up in matrix / list |
| **D-Pad Down** | Arrow Down | `'ArrowDown'` | Navigate down in matrix / list |
| **D-Pad Left** | Arrow Left | `'ArrowLeft'` | Navigate left in matrix / list |
| **D-Pad Right** | Arrow Right | `'ArrowRight'` | Navigate right in matrix / list |
| **Center / OK** | Enter / Return | `'Enter'` | Execute `data-action` on focused element |
| **Fn Key** | `F` | `'f'`, `'F'` | Trigger `fn-select-unuploaded` |
| **C1 Key** | `C` | `'c'`, `'C'` | Trigger `toggle-filter` |
| **Menu Key** | Escape / `M` | `'Escape'`, `'m'`, `'M'` | Navigation back / Abort action |

### 5.2 Gallery 2D Spatial Navigation Algorithm
For the 4-column gallery grid (`GRID_COLS = 4`):
```javascript
// Index calculation logic for 4-column grid
if (e.key === 'ArrowRight') {
    if (inGrid && (currentFocusIndex + 1) % 4 !== 0 && currentFocusIndex + 1 < gridItemsCount) {
        newIndex = currentFocusIndex + 1;
    } else if (!inGrid) {
        newIndex = Math.min(maxIndex, currentFocusIndex + 1);
    }
}
else if (e.key === 'ArrowLeft') {
    if (inGrid && currentFocusIndex % 4 !== 0) {
        newIndex = currentFocusIndex - 1;
    } else if (!inGrid) {
        newIndex = Math.max(gridItemsCount, currentFocusIndex - 1);
    }
}
else if (e.key === 'ArrowDown') {
    if (inGrid) {
        newIndex = currentFocusIndex + 4;
        if (newIndex >= gridItemsCount) newIndex = gridItemsCount; // Move to bottom HUD
    }
}
else if (e.key === 'ArrowUp') {
    if (inGrid) {
        newIndex = Math.max(0, currentFocusIndex - 4);
    } else {
        newIndex = Math.max(0, gridItemsCount - 1); // Jump back into grid bottom row
    }
}
```

---

## 6. Performance & Memory Guidelines for Android 2.3

1. **Avoid Layout Thrashing:** When updating progress bars (`#upload-progress-bar` or `#connecting-progress-bar`), modify `style.width` via direct element reference instead of rebuilding DOM nodes or re-rendering whole containers.
2. **Limit Image Buffers:** Do NOT load real full-resolution image files into HTML `<img>` elements. Generate low-res DOM placeholders or scale inline CSS canvas tiles to avoid camera Out-Of-Memory (OOM) crashes.
3. **Clear Timer Garbage:** Ensure all `setTimeout` and `setInterval` handles generated during connection sequences (`connectionTimers`) are explicitly stored in an array and cleared with `clearTimeout()` upon screen transitions or cancellations.
4. **CSS Animation Prohibition:** Avoid CSS `@keyframes` animations on properties like `width`, `height`, or `margin`. Use direct JavaScript state steps to conserve GPU cycles.

---

## 7. Developer Implementation Checklist

- [ ] Verify HTML loads inside a standard WebView without external HTTP dependencies (all scripts/fonts self-contained or bundled).
- [ ] Confirm `854x480` viewport display renders without horizontal or vertical root scrollbars.
- [ ] Test D-Pad wrap-around logic across Main Menu, Gallery, and Settings screens.
- [ ] Ensure `[MENU]` key correctly aborts active connection/upload timers and safely returns to `screen-menu`.
- [ ] Test visibility of `#FFD600` focus ring on actual camera LCD in bright lighting conditions.