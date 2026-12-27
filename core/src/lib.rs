//! Quick panel engine: layout, gestures and animation physics. Units are dp on a 390-wide sheet.
//! Every frame is emitted as a short list of drawing commands that Android paints on the GPU,
//! which also lets it draw text in any language, app icons and pictures.
use std::collections::HashMap;
#[cfg(target_os = "android")]
mod jni_api;

pub const DOWN: i32 = 0;
pub const MOVE: i32 = 1;
pub const UP: i32 = 2;
pub const CANCEL: i32 = 3;

// actions; PanelView.java uses the same numbers
pub const NONE: i32 = 0;
pub const BRIGHTNESS: i32 = 1;
pub const VOLUME: i32 = 2;
pub const PLAY: i32 = 50;
pub const PREV: i32 = 51;
pub const NEXT: i32 = 52;
pub const SETTINGS: i32 = 60;
pub const POWER: i32 = 61;
pub const EDIT: i32 = 62;
pub const CLEAR: i32 = 63;
pub const RECENTS: i32 = 64;
pub const OPEN_WIFI: i32 = 70;
pub const OPEN_BLUETOOTH: i32 = 71;
pub const DETAIL_TOGGLE: i32 = 72;
pub const DETAIL_MORE: i32 = 73;
pub const DETAIL_DONE: i32 = 74;
/// Handled inside the engine; Android only needs it for a haptic tick.
pub const EXPANDED: i32 = 80;
pub const CLOSE: i32 = 99;
/// The sheet was pulled out to full screen; Android only needs it for a haptic tick.
pub const EXPANDED_FULL: i32 = 81;

// what the main view holds
pub const ALL: i32 = 0;
pub const NOTIFICATIONS: i32 = 1;
pub const CONTROLS: i32 = 2;
pub const TILE: i32 = 100; // + tile
pub const TILE_LONG: i32 = 200; // + tile
pub const ROW: i32 = 1000; // + row
pub const DISMISS: i32 = 2000; // + row
pub const ACTION: i32 = 4000; // + row * 4 + button

// drawing commands
pub const RECT: i32 = 0; // x y w h tl tr br bl colour
pub const GRADIENT: i32 = 1; // x y w h radius colour colour
pub const ICON: i32 = 2; // id x y size colour filled
pub const TEXT: i32 = 3; // source x y size colour bold maxWidth align lines
pub const IMAGE: i32 = 4; // source x y w h radius alpha
pub const CLIP: i32 = 5; // x y w h radius
pub const RESTORE: i32 = 6;

// row flags
pub const F_HIGHLIGHT: i32 = 1;
pub const F_DISMISSIBLE: i32 = 2;
pub const F_SIMPLE: i32 = 4;
pub const F_PICTURE: i32 = 8;
pub const F_LARGE_ICON: i32 = 16;
// bits 5-6: number of buttons, bits 8-12: lines of text, bit 16: has progress, bits 17-23: percent
pub const F_PROGRESS: i32 = 1 << 16;

// text sources: fixed strings, then the panel's own strings, then row fields
pub const PANEL_TEXT: i32 = 1000; // time, date, battery, status, wifi name, list title, song, artist, player
pub const ROW_TEXT: i32 = 2000; // + list * 1000 + row * 16 + field: app, time, title, text, button 1..3
pub const ROW_IMAGE: i32 = 10; // + row * 4 + (app icon, large icon, picture)

/// Order must match Controls.java. 0..4 are wide, then two pages of eight.
pub const STRINGS: [&str; 28] = [
    "Internet", "Bluetooth", "Do Not Disturb", "Quick Share",
    "Torch", "Cast", "Alarm", "Airplane", "Rotate", "Screenshot", "Hotspot", "Location",
    "Data", "Saver", "Dark", "Sound", "NFC", "Camera", "Lock", "Data saver",
    "On", "Off", "Clear all", "More settings", "Done", "Notifications", "No new notifications", "Now playing",
];
const WIDE: usize = 4;

pub const ICONS: [&str; 51] = [
    "M3 9a14 14 0 0 1 18 0M6.5 13a9 9 0 0 1 11 0M10 17a4 4 0 0 1 4 0M12 20h.01",
    "M7 7l10 10-5 4V3l5 4L7 17",
    "M12 3a9 9 0 1 0 0 18a9 9 0 0 0 0-18M8 12h8",
    "M4 9a8 8 0 0 1 15-1h-4M20 15a8 8 0 0 1-15 1h4",
    "M8 3h8v4l-2 3v11h-4V10L8 7zM8 7h8",
    "M4 9V5h16v14h-6M4 13a6 6 0 0 1 6 6M4 16a3 3 0 0 1 3 3M4 19h.01",
    "M12 6a7 7 0 1 0 0 14a7 7 0 0 0 0-14M12 10v3l2 2M4 6l3-3M20 6l-3-3",
    "M12 3v18M12 9l-9 5M12 9l9 5M12 18l-4 3M12 18l4 3",
    "M20 12a8 8 0 0 1-14 5M4 12a8 8 0 0 1 14-5M18 3v4h-4M6 21v-4h4",
    "M4 8V4h4M16 4h4v4M20 16v4h-4M8 20H4v-4M9 12h6",
    "M12 12h.01M8 16a6 6 0 1 1 8 0M5 19a10 10 0 1 1 14 0",
    "M12 21s7-6 7-11a7 7 0 0 0-14 0c0 5 7 11 7 11zM12 10h.01",
    "M7 20V6M4 9l3-3 3 3M17 4v14M14 15l3 3 3-3",
    "M9 3h6M7 5h10v16H7zM12 9v8M8 13h8",
    "M20 14A8 8 0 0 1 10 4a8 8 0 1 0 10 10z",
    "M4 9v6h4l5 5V4L8 9zM16 9a4 4 0 0 1 0 6",
    "M4 4h16v16H4zM8 16V8l8 8V8",
    "M4 8h4l2-3h4l2 3h4v11H4zM12 10a3 3 0 1 0 0 6a3 3 0 0 0 0-6",
    "M6 11h12v10H6zM8 11V7a4 4 0 0 1 8 0v4",
    "M12 3a9 9 0 1 0 0 18a9 9 0 0 0 0-18M12 8v8M8 12h8",
    "M12 8a4 4 0 1 0 0 8a4 4 0 0 0 0-8M12 2v3M12 19v3M2 12h3M19 12h3M5 5l2 2M17 17l2 2M19 5l-2 2M7 17l-2 2", // 20 sun
    "M4 9v6h4l5 5V4L8 9zM16 9a4 4 0 0 1 0 6M18.5 6.5a8 8 0 0 1 0 11", // 21 speaker
    "M4 4l16 16", // 22 slash
    "M9 6l6 6-6 6", // 23 chevron right
    "M3 17v4h4L18 10l-4-4zM15 5l4 4 2-2-4-4z", // 24 pencil
    "M4 7h10M18 7h2M4 17h2M10 17h10M16 5v4M8 15v4", // 25 sliders
    "M12 3v9M7 6a8 8 0 1 0 10 0", // 26 power
    "M6 5h2v14H6zM20 5v14L9 12z", // 27 previous
    "M16 5h2v14h-2zM4 5l11 7-11 7z", // 28 next
    "M8 5l11 7-11 7z", // 29 play
    "M7 5h4v14H7zM13 5h4v14h-4z", // 30 pause
    "M6 9l6 6 6-6", // 31 chevron down
    "M6 15l6-6 6 6", // 32 chevron up
    "M6 16V11a6 6 0 0 1 12 0v5l2 2H4zM10 21h4", // 33 bell
    "M7 5h10v14H7zM3 8v8M21 8v8", // 34 recent apps
    "M5 5h4v4H5zM15 5h4v4h-4zM5 15h4v4H5zM15 15h4v4h-4z", // 35
    "M4 6h16v5H4zM4 13h16v5H4zM7 8.5h.01M7 15.5h.01", // 36
    "M12 3a9 9 0 1 0 0 18a9 9 0 0 0 0-18M12 11v6M12 7h.01", // 37
    "M12 4h.01M5 8l7 1.5L19 8M12 9.5V14l-4 6M12 14l4 6", // 38
    "M12 4a4 4 0 1 0 0 8a4 4 0 0 0 0-8M4 20a8 8 0 0 1 16 0", // 39
    "M12 3a9 9 0 1 0 0 18a9 9 0 0 0 0-18M3 12h18M12 3c-5 5-5 13 0 18c5-5 5-13 0-18", // 40
    "M12 3l8 3v6c0 5-4 8-8 9c-4-1-8-4-8-9V6z", // 41
    "M4 11l8-7 8 7v9h-5v-6H9v6H4z", // 42
    "M10 4a6 6 0 1 0 0 12a6 6 0 0 0 0-12M15 15l5 5", // 43
    "M12 3l2 7 7 2-7 2-2 7-2-7-7-2 7-2z", // 44
    "M8 8a4 4 0 1 0 0 8a4 4 0 0 0 0-8M12 12h9M18 12v4", // 45
    "M7 8V3h10v5M5 8h14v8h-2v5H7v-5H5z", // 46
    "M5 20V11M12 20V4M19 20v-7", // 47
    "M9 7l-5 5 5 5M15 7l5 5-5 5", // 48
    "M19 12H5M11 6l-6 6 6 6", // 49
    "M7 3h10v18H7zM11 18h2", // 50
];

#[derive(Clone, Copy, Debug)]
pub struct R { pub x: f32, pub y: f32, pub w: f32, pub h: f32 }
impl R {
    fn has(&self, x: f32, y: f32) -> bool { x >= self.x && x <= self.x + self.w && y >= self.y && y <= self.y + self.h }
    fn inset(&self, d: f32) -> R { R { x: self.x + d, y: self.y + d * 0.6, w: self.w - 2.0 * d, h: self.h - 1.2 * d } }
}
fn r(x: f32, y: f32, w: f32, h: f32) -> R { R { x, y, w, h } }

const BRIGHT: R = R { x: 16.0, y: 80.0, w: 358.0, h: 48.0 };
const VOL: R = R { x: 16.0, y: 132.0, w: 358.0, h: 44.0 };
const TILES_Y: f32 = 184.0;
const SMALL_Y: f32 = TILES_Y + 132.0;
const BUTTONS_Y: f32 = 468.0;
const CLEAR_BTN: R = R { x: 16.0, y: BUTTONS_Y, w: 110.0, h: 42.0 };
const RECENTS_BTN: R = R { x: 176.0, y: BUTTONS_Y, w: 42.0, h: 42.0 };
const EDIT_BTN: R = R { x: 228.0, y: BUTTONS_Y, w: 42.0, h: 42.0 };
const SETTINGS_BTN: R = R { x: 280.0, y: BUTTONS_Y, w: 42.0, h: 42.0 };
const POWER_BTN: R = R { x: 332.0, y: BUTTONS_Y, w: 42.0, h: 42.0 };
const MEDIA_Y: f32 = 522.0;
const MEDIA_H: f32 = 116.0;
const TOGGLE: R = R { x: 310.0, y: 82.0, w: 60.0, h: 34.0 };
const DETAIL_TOP: f32 = 136.0;
/// Below the clock. In the main view everything from here down scrolls together.
const HEADER: f32 = 76.0;
const GAP: f32 = 8.0;

/// Position of a tile when its page is showing.
pub fn tile_rect(i: usize) -> R {
    let col = (358.0 - 24.0) / 4.0;
    let (c, row, span) = if i < WIDE { ((i % 2) * 2, i / 2, 2) } else { ((i - WIDE) % 4, 2 + ((i - WIDE) % 8) / 4, 1) };
    r(16.0 + c as f32 * (col + 8.0), TILES_Y + row as f32 * 66.0, col * span as f32 + 8.0 * (span - 1) as f32, 60.0)
}
fn page_of(i: usize) -> usize { if i < WIDE { 0 } else { (i - WIDE) / 8 } }

struct Row { id: i32, flags: i32, open: bool, h: f32, appear: f32, x: f32, gone: f32, fling: f32 }
impl Row {
    fn simple(&self) -> bool { self.flags & F_SIMPLE != 0 }
    fn lines(&self) -> f32 { ((self.flags >> 8) & 31) as f32 }
    fn buttons(&self) -> usize { ((self.flags >> 5) & 3) as usize }
    fn progress(&self) -> Option<f32> { (self.flags & F_PROGRESS != 0).then(|| ((self.flags >> 17) & 127) as f32 / 100.0) }
    pub fn expandable(&self) -> bool { !self.simple() && (self.lines() > 1.0 || self.flags & F_PICTURE != 0 || self.buttons() > 0) }
    fn full_height(&self) -> f32 {
        if self.simple() { return 60.0; }
        let bar = if self.progress().is_some() { 14.0 } else { 0.0 };
        if !self.open { return 82.0 + bar; }
        let mut h = 58.0 + self.lines() * 18.0 + bar + 10.0;
        if self.flags & F_PICTURE != 0 { h += 174.0; }
        if self.buttons() > 0 { h += 42.0; }
        h.max(82.0)
    }
}

/// Collects drawing commands, shifted and faded as a whole.
struct Out { v: Vec<i32>, dx: f32, dy: f32, alpha: f32 }
impl Out {
    fn f(&mut self, x: f32) { self.v.push(x.to_bits() as i32); }
    fn colour(&self, c: u32) -> i32 {
        let a = ((c >> 24) as f32 * self.alpha.clamp(0.0, 1.0)).round() as u32;
        (a << 24 | c & 0x00ff_ffff) as i32
    }
    fn xywh(&mut self, q: R) { self.f(q.x + self.dx); self.f(q.y + self.dy); self.f(q.w); self.f(q.h); }
    fn rect(&mut self, q: R, corners: [f32; 4], c: u32) {
        if q.w <= 0.0 || q.h <= 0.0 || self.alpha <= 0.004 { return; }
        self.v.push(RECT);
        self.xywh(q);
        for k in corners { self.f(k); }
        let c = self.colour(c);
        self.v.push(c);
    }
    fn round(&mut self, q: R, radius: f32, c: u32) { self.rect(q, [radius; 4], c) }
    fn gradient(&mut self, q: R, radius: f32, a: u32, b: u32) {
        self.v.push(GRADIENT);
        self.xywh(q);
        self.f(radius);
        let (a, b) = (self.colour(a), self.colour(b));
        self.v.extend([a, b]);
    }
    fn icon(&mut self, id: usize, x: f32, y: f32, size: f32, c: u32, filled: bool) {
        if self.alpha <= 0.004 { return; }
        self.v.extend([ICON, id as i32]);
        self.f(x + self.dx); self.f(y + self.dy); self.f(size);
        let c = self.colour(c);
        self.v.extend([c, filled as i32]);
    }
    /// `y` is the first baseline; align 0 left, 1 centre on x, 2 end at x.
    fn text(&mut self, source: i32, x: f32, y: f32, size: f32, c: u32, bold: bool, max: f32, align: i32, lines: i32) {
        if self.alpha <= 0.004 { return; }
        self.v.extend([TEXT, source]);
        self.f(x + self.dx); self.f(y + self.dy); self.f(size);
        let c = self.colour(c);
        self.v.extend([c, bold as i32]);
        self.f(max);
        self.v.extend([align, lines]);
    }
    fn image(&mut self, source: i32, q: R, radius: f32, alpha: f32) {
        if self.alpha <= 0.004 { return; }
        self.v.extend([IMAGE, source]);
        self.xywh(q);
        self.f(radius);
        self.f(self.alpha.clamp(0.0, 1.0) * alpha);
    }
    fn clip(&mut self, q: R, radius: f32) { self.v.push(CLIP); self.xywh(q); self.f(radius); }
    fn restore(&mut self) { self.v.push(RESTORE); }
}

fn mix(a: u32, b: u32, t: f32) -> u32 {
    let t = t.clamp(0.0, 1.0);
    let ch = |s: u32| (((a >> s) & 255) as f32 * (1.0 - t) + ((b >> s) & 255) as f32 * t).round() as u32;
    ch(24) << 24 | ch(16) << 16 | ch(8) << 8 | ch(0)
}
fn alpha(c: u32, a: f32) -> u32 { mix(c & 0x00ff_ffff, c | 0xff00_0000, a) }
/// Relative luminance, 0 (black) to 1 (white).
fn luminance(c: u32) -> f32 {
    let ch = |s: u32| (((c >> s) & 255) as f32 / 255.0).powf(2.2);
    0.2126 * ch(16) + 0.7152 * ch(8) + 0.0722 * ch(0)
}

struct Theme { back: u32, text: u32, dim: u32, off: u32, card: u32, accent: u32, on: u32, chip: u32, chip_fg: u32, mark: u32 }

#[derive(Clone, Copy, PartialEq, Debug)]
enum Drag { Undecided, Brightness, Volume, Scroll, Page, Row(i32), Expand, Close }

/// Moves `v` a share of the way to `t`; true while it is still on the way.
fn ease(v: &mut f32, t: f32, dt: f32, speed: f32, slack: f32) -> bool {
    let d = t - *v;
    if d.abs() <= slack { *v = t; return false; }
    *v += d * (1.0 - (-speed * dt).exp());
    true
}
fn out_cubic(t: f32) -> f32 { 1.0 - (1.0 - t.clamp(0.0, 1.0)).powi(3) }

pub struct Panel {
    /// a single floating notification card instead of the whole panel
    pub popup: bool,
    /// covers the whole screen
    pub full: bool,
    /// landscape: controls on the left, music and notifications on the right
    pub wide: bool,
    pub full_height: f32,
    /// ALL, NOTIFICATIONS or CONTROLS
    pub view: i32,
    pub mask: u32,
    pub brightness: f32,
    pub volume: f32,
    /// position in the song, 0..1
    pub progress: f32,
    pub playing: bool,
    pub has_media: bool,
    pub dark: bool,
    pub no_internet: bool,
    pub has_ssid: bool,
    pub accent: u32,
    pub max_height: f32,
    pub page: usize,
    pub detail_on: bool,
    detail: i32,
    list_kind: i32,
    rows: [Vec<Row>; 2],
    loaded: [bool; 2],
    scroll: f32,
    /// where the main view was while a list is open
    saved: f32,
    /// scroll position being glided to, so that an opened card ends up on screen
    glide: Option<f32>,
    velocity: f32,
    events: Vec<i32>,
    // animation state
    anim: [f32; 20],
    press: [f32; 28],
    pressed: Option<i32>,
    page_pos: f32,
    detail_t: f32,
    knob: f32,
    play_t: f32,
    media_t: f32,
    shown: [f32; 2],
    height: f32,
    since_open: f32,
    ripple: Option<(R, f32, f32, f32, f32)>,
    clearing: f32,
    // gesture
    drag: Drag,
    start: (f32, f32),
    last: (f32, f32),
    last_ms: i64,
    grab_scroll: f32,
    long_fired: bool,
    /// how far an upward swipe has carried the sheet, and how fast the finger is going
    pull: f32,
    pull_speed: f32,
    swipe_speed: f32,
    /// popup joined to the top and sides of the screen, `inset` being the status bar it covers
    pub attached: bool,
    pub inset: f32,
}

impl Default for Panel {
    fn default() -> Panel {
        Panel {
            popup: false, full: false, wide: false, full_height: 860.0, view: ALL, mask: 0, brightness: 0.5, volume: 0.5, progress: 0.0, playing: false, has_media: false, dark: false,
            no_internet: false, has_ssid: false, accent: 0, max_height: 760.0, page: 0, detail_on: false,
            detail: 0, list_kind: 1, rows: [Vec::new(), Vec::new()], loaded: [false; 2], scroll: 0.0, saved: 0.0, glide: None, velocity: 0.0,
            events: Vec::new(), anim: [0.0; 20], press: [0.0; 28], pressed: None, page_pos: 0.0, detail_t: 0.0,
            knob: 0.0, play_t: 0.0, media_t: 0.0, shown: [0.5, 0.5], height: 0.0, since_open: 10.0, ripple: None,
            clearing: -1.0, drag: Drag::Undecided, start: (0.0, 0.0), last: (0.0, 0.0), last_ms: 0,
            grab_scroll: 0.0, long_fired: false, pull: 0.0, pull_speed: 0.0, swipe_speed: 0.0, attached: false, inset: 0.0,
        }
    }
}

impl Panel {
    /// Takes the toggle states; `snap` jumps straight there, used just before the sheet appears.
    pub fn set_state(&mut self, mask: u32, snap: bool) {
        self.mask = mask;
        if snap {
            for i in 0..20 { self.anim[i] = ((mask >> i) & 1) as f32; }
            self.shown = [self.brightness, self.volume];
            self.media_t = self.has_media as i32 as f32;
            self.play_t = self.playing as i32 as f32;
            self.height = self.target_height();
        }
    }

    /// Starts the entrance animation.
    pub fn opened(&mut self) { self.since_open = 0.0; }

    pub fn detail(&self) -> i32 { self.detail }

    /// While swiping up to close: how far the sheet should have moved with the finger.
    pub fn pull(&self) -> f32 { self.pull }

    pub fn set_detail(&mut self, kind: i32) {
        if kind != self.detail {
            if self.detail == 0 { self.saved = self.scroll; }
            self.scroll = if kind == 0 { self.saved } else { 0.0 };
            self.velocity = 0.0;
            self.glide = None;
            if kind != 0 {
                if kind != self.list_kind { self.rows[1].clear(); self.loaded[1] = false; }
                self.list_kind = kind;
                self.knob = self.detail_on as i32 as f32;
            }
        }
        self.detail = kind;
    }

    /// `list` 0 is notifications, 1 the open Wi-Fi or Bluetooth list. Rows keep their state by id.
    pub fn set_rows(&mut self, list: usize, ids: &[i32], flags: &[i32]) {
        let list = list.min(1);
        let first = !self.loaded[list];
        self.loaded[list] = true;
        let mut old: HashMap<i32, Row> = self.rows[list].drain(..).map(|w| (w.id, w)).collect();
        for (i, (&id, &f)) in ids.iter().zip(flags).take(60).enumerate() {
            let mut row = old.remove(&id).unwrap_or(Row {
                id, flags: f, open: false, h: 0.0, x: 0.0, gone: 0.0, fling: 0.0,
                // rows already there when the panel opens cascade in; later arrivals grow in
                appear: if first { -0.06 * i.min(8) as f32 } else { 0.0 },
            });
            row.flags = f;
            if first || row.h == 0.0 { row.h = if first { row.full_height() } else { 1.0 }; }
            self.rows[list].push(row);
        }
    }

    fn live(&self) -> usize { (self.detail != 0) as usize }

    fn list_top(&self) -> f32 {
        if self.popup { return 6.0 + if self.attached { self.inset } else { 0.0 }; }
        if self.detail != 0 { DETAIL_TOP } else { self.rows_start() }
    }
    /// Where the notifications begin in the main view, before scrolling.
    fn rows_start(&self) -> f32 {
        if self.wide { 12.0 + self.media_t * (MEDIA_H + 10.0) }
        else if self.view == NOTIFICATIONS { HEADER + 6.0 } else { BUTTONS_Y + 56.0 + self.media_t * (MEDIA_H + 10.0) }
    }
    fn has_list(&self) -> bool { self.detail != 0 || self.view != CONTROLS }
    /// Top edge of the part that scrolls.
    fn view_top(&self) -> f32 {
        if self.popup || (self.wide && self.detail == 0) { 0.0 } else if self.detail != 0 { DETAIL_TOP } else { HEADER }
    }
    /// How far the main view's controls have moved up.
    fn lift(&self) -> f32 { if self.wide { 0.0 } else if self.detail == 0 { self.scroll } else { self.saved } }
    pub fn width(&self) -> f32 { if self.wide { 780.0 } else { 390.0 } }
    /// Left edge of the column the list is in.
    fn column(&self) -> f32 { if !self.wide { 0.0 } else if self.detail != 0 { 195.0 } else { 390.0 } }
    /// Top of the music card before scrolling.
    fn media_top(&self) -> f32 { if self.wide { 12.0 } else { MEDIA_Y } }
    fn footer(&self) -> f32 { if self.popup { if self.attached { 22.0 } else { 4.0 } } else if self.detail != 0 || self.view == NOTIFICATIONS { 74.0 } else { 26.0 } }

    fn content(&self) -> f32 {
        if !self.has_list() { return 0.0; }
        self.rows[self.live()].iter().map(|w| w.h + GAP).sum()
    }
    fn settled_content(&self) -> f32 {
        if !self.has_list() { return 0.0; }
        let l = self.live();
        let sum: f32 = self.rows[l].iter().filter(|w| w.gone == 0.0).map(|w| w.full_height() + GAP).sum();
        // room for the "nothing new" note
        if self.rows[l].is_empty() { 44.0 } else { sum }
    }
    /// The sheet never grows past max_height, so part of the screen stays free.
    fn target_height(&self) -> f32 {
        if (self.full || self.wide) && !self.popup { return self.full_height; }
        if self.popup && self.attached {
            // tall enough to cover the system's own banner underneath
            return (self.list_top() + self.settled_content() + self.footer()).max(self.inset + 168.0);
        }
        (self.list_top() + self.settled_content() + self.footer()).min(self.max_height)
    }
    pub fn height(&self) -> f32 { if self.height > 0.0 { self.height } else { self.target_height() } }

    fn list_bottom(&self) -> f32 { (self.height() - self.footer()).max(self.view_top()) }
    fn max_scroll(&self) -> f32 { (self.list_top() + self.content() - self.list_bottom()).max(0.0) }

    /// Rows of the list on screen as (index, rectangle).
    pub fn visible_rows(&self) -> Vec<(usize, R)> {
        if !self.has_list() { return Vec::new(); }
        let (top, bottom) = (self.view_top(), self.list_bottom());
        let mut y = self.list_top() - self.scroll;
        let mut out = Vec::new();
        for (i, w) in self.rows[self.live()].iter().enumerate() {
            if y + w.h > top && y < bottom { out.push((i, r(16.0 + self.column() + w.x, y, 358.0, w.h))); }
            y += w.h + GAP;
        }
        out
    }

    fn row_at(&self, x: f32, y: f32) -> Option<(usize, R)> {
        if y < self.view_top() || y > self.list_bottom() { return None; }
        self.visible_rows().into_iter().find(|(_, q)| q.has(x, y))
    }

    fn done_btn(&self) -> R { r(284.0, self.height() - 64.0, 90.0, 42.0) }
    fn more_btn(&self) -> R { r(16.0, self.height() - 64.0, 140.0, 42.0) }

    /// The next thing Android has to do now that an animation has finished, or NONE.
    pub fn next_event(&mut self) -> i32 { if self.events.is_empty() { NONE } else { self.events.remove(0) } }

    /// Advances every animation by `dt` seconds; true while something is still moving.
    pub fn tick(&mut self, dt: f32) -> bool {
        let mut moving = false;
        for i in 0..20 {
            let t = ((self.mask >> i) & 1) as f32;
            moving |= ease(&mut self.anim[i], t, dt, 14.0, 0.005);
        }
        for i in 0..self.press.len() {
            let t = if self.pressed.and_then(press_slot) == Some(i) { 1.0 } else { 0.0 };
            moving |= ease(&mut self.press[i], t, dt, 22.0, 0.01);
        }
        if self.drag != Drag::Page { moving |= ease(&mut self.page_pos, self.page as f32, dt, 13.0, 0.002); }
        moving |= ease(&mut self.detail_t, (self.detail != 0) as i32 as f32, dt, 13.0, 0.004);
        moving |= ease(&mut self.knob, self.detail_on as i32 as f32, dt, 18.0, 0.005);
        moving |= ease(&mut self.play_t, self.playing as i32 as f32, dt, 14.0, 0.005);
        moving |= ease(&mut self.media_t, self.has_media as i32 as f32, dt, 12.0, 0.004);
        let want = [self.brightness, self.volume];
        for k in 0..2 {
            let dragging = self.drag == if k == 0 { Drag::Brightness } else { Drag::Volume };
            moving |= ease(&mut self.shown[k], want[k], dt, if dragging { 60.0 } else { 12.0 }, 0.002);
        }
        if self.since_open < 1.0 { self.since_open += dt; moving = true; }
        if let Some(rp) = &mut self.ripple {
            rp.3 += dt;
            moving = true;
            if rp.3 > 0.45 { self.ripple = None; }
        }

        if self.clearing >= 0.0 {
            self.clearing += dt;
            moving = true;
            let t = self.clearing;
            for (i, w) in self.rows[0].iter_mut().enumerate() {
                if w.flags & F_DISMISSIBLE != 0 && w.fling == 0.0 && t > i.min(8) as f32 * 0.05 { w.fling = 1.0; }
            }
            if t > 0.75 { self.clearing = -1.0; self.events.push(CLEAR); }
        }

        for l in 0..2 {
            for (i, w) in self.rows[l].iter_mut().enumerate() {
                if w.appear < 1.0 { w.appear = (w.appear + dt * 4.0).min(1.0); moving = true; }
                if w.fling != 0.0 {
                    if w.x.abs() < 420.0 {
                        w.x += w.fling * 2200.0 * dt;
                        moving = true;
                    } else if self.clearing < 0.0 && w.gone == 0.0 {
                        w.gone = 0.001;
                    }
                } else if !(self.drag == Drag::Row(w.id) && l == 0) {
                    moving |= ease(&mut w.x, 0.0, dt, 16.0, 0.5);
                }
                if w.gone > 0.0 && w.gone < 1.0 {
                    // close the gap, then tell Android to drop the notification
                    moving = true;
                    w.gone = (w.gone + dt * 6.0).min(1.0);
                    if w.gone >= 1.0 { self.events.push(DISMISS + i as i32); }
                }
                let full = if w.gone > 0.0 { w.full_height() * (1.0 - out_cubic(w.gone)) - GAP * out_cubic(w.gone) } else { w.full_height() };
                if w.gone > 0.0 { w.h = full; } else { moving |= ease(&mut w.h, full, dt, 16.0, 0.6); }
            }
        }

        if self.drag != Drag::Scroll {
            let max = self.max_scroll();
            if self.velocity.abs() > 8.0 {
                self.scroll += self.velocity * dt;
                // much more friction once past either end
                let friction = if self.scroll < 0.0 || self.scroll > max { 22.0 } else { 3.2 };
                self.velocity *= (-friction * dt).exp();
                moving = true;
            } else {
                self.velocity = 0.0;
                if self.glide.map_or(false, |g| (g - self.scroll).abs() < 1.0) { self.glide = None; }
                let inside = self.glide.unwrap_or(self.scroll).clamp(0.0, max);
                moving |= ease(&mut self.scroll, inside, dt, 14.0, 0.5);
            }
        }

        let target = self.target_height();
        if self.height <= 0.0 { self.height = target; }
        // while being pulled it follows the finger instead
        if self.drag != Drag::Expand { moving |= ease(&mut self.height, target, dt, 15.0, 0.6); }
        moving
    }

    fn hit(&self, x: f32, y: f32) -> i32 {
        if x < 0.0 || x > self.width() || y > self.height() { return if self.popup { NONE } else { CLOSE }; }
        if let Some((i, q)) = self.row_at(x, y) {
            let w = &self.rows[self.live()][i];
            if self.detail == 0 && !w.simple() {
                if w.expandable() && x > q.x + q.w - 56.0 && y < q.y + 40.0 { return EXPANDED; }
                let n = w.buttons();
                if w.open && n > 0 && y > q.y + q.h - 44.0 {
                    let k = (((x - q.x) / (q.w / n as f32)) as usize).min(n - 1);
                    return ACTION + (i * 4 + k) as i32;
                }
            }
            return ROW + i as i32;
        }
        if self.popup { return NONE; }
        if self.detail != 0 {
            let x = x - self.column();
            if TOGGLE.has(x, y) { return DETAIL_TOGGLE; }
            if self.more_btn().has(x, y) { return DETAIL_MORE; }
            if self.done_btn().has(x, y) { return DETAIL_DONE; }
            return NONE;
        }
        if self.view == NOTIFICATIONS {
            let clear = r(140.0, self.height() - 64.0, 110.0, 42.0);
            return if clear.has(x, y) && !self.rows[0].is_empty() { CLEAR } else { NONE };
        }
        // the music card sits above the notifications, in whichever column those are
        let media_x = x - self.column();
        let media_y = y + if self.wide { self.scroll } else { self.lift() };
        if self.has_media && media_x >= 16.0 && media_x <= 374.0 && media_y >= self.media_top() && media_y <= self.media_top() + MEDIA_H
                && y >= self.view_top() && y <= self.list_bottom() {
            if media_y > self.media_top() + 50.0 {
                if media_x >= 314.0 { return PLAY; }
                if media_x >= 268.0 { return NEXT; }
                if media_x >= 222.0 { return PREV; }
            }
            return NONE;
        }
        if x > 390.0 || (!self.wide && (y < HEADER || y > self.list_bottom())) { return NONE; }
        let y = y + self.lift();
        for i in 0..20 {
            let q = tile_rect(i);
            if (i < WIDE || page_of(i) == self.page) && q.has(x, y) {
                // Wi-Fi and Bluetooth: the icon toggles, the name opens the list
                if i < 2 && x > q.x + 62.0 { return if i == 0 { OPEN_WIFI } else { OPEN_BLUETOOTH }; }
                return TILE + i as i32;
            }
        }
        if self.view == ALL && CLEAR_BTN.has(x, y) && !self.rows[0].is_empty() { return CLEAR; }
        if RECENTS_BTN.has(x, y) { return RECENTS; }
        if EDIT_BTN.has(x, y) { return EDIT; }
        if SETTINGS_BTN.has(x, y) { return SETTINGS; }
        if POWER_BTN.has(x, y) { return POWER; }
        NONE
    }

    fn slide(&mut self, x: f32) -> i32 {
        let v = ((x - BRIGHT.x) / BRIGHT.w).clamp(0.0, 1.0);
        if self.drag == Drag::Volume { self.volume = v; VOLUME } else { self.brightness = v; BRIGHTNESS }
    }

    /// `ms` is the time of the event, used to work out how fast a list was flicked.
    pub fn touch(&mut self, kind: i32, x: f32, y: f32, ms: i64) -> i32 {
        match kind {
            DOWN => {
                self.start = (x, y);
                self.last = (x, y);
                self.last_ms = ms;
                self.long_fired = false;
                self.pressed = None;
                self.pull = 0.0;
                self.pull_speed = 0.0;
                self.swipe_speed = 0.0;
                self.drag = Drag::Undecided;
                // a touch stops a moving list instead of opening something
                let flying = self.velocity.abs() > 60.0;
                self.velocity = 0.0;
                self.glide = None;
                if flying { self.long_fired = true; return NONE; }
                let controls = !self.popup && self.detail == 0 && self.view != NOTIFICATIONS && x <= 390.0 && (self.wide || y >= HEADER);
                if controls && BRIGHT.has(x, y + self.lift()) { self.drag = Drag::Brightness; return self.slide(x); }
                if controls && VOL.has(x, y + self.lift()) { self.drag = Drag::Volume; return self.slide(x); }
                let h = self.hit(x, y);
                self.pressed = (h != NONE).then_some(h);
                NONE
            }
            MOVE => {
                let (dx, dy) = (x - self.start.0, y - self.start.1);
                if self.drag == Drag::Undecided && dx.abs().max(dy.abs()) > 9.0 {
                    self.pressed = None;
                    // swiping up from the handle always closes; elsewhere it scrolls first
                    // in landscape only the notification column scrolls
                    let inside = self.start.1 >= self.view_top() && self.start.1 <= self.list_bottom()
                        && (!self.wide || self.detail != 0 || self.start.0 > 390.0);
                    let lifted = self.start.1 + self.lift();
                    self.drag = if self.popup {
                        match self.rows[0].first() {
                            Some(w) if dx.abs() > dy.abs() => Drag::Row(w.id),
                            _ => Drag::Close,
                        }
                    } else if dx.abs() > dy.abs() {
                        match self.row_at(self.start.0, self.start.1) {
                            Some((i, _)) if self.detail == 0 => Drag::Row(self.rows[0][i].id),
                            _ if self.detail == 0 && self.view != NOTIFICATIONS && (inside || (self.wide && self.start.0 <= 390.0)) && lifted >= SMALL_Y - 4.0 && lifted < BUTTONS_Y => Drag::Page,
                            _ => Drag::Close,
                        }
                    } else if dy > 0.0 && self.scroll <= 0.5 && !self.full && !self.wide && self.detail == 0 {
                        // already at the top, so pulling further stretches the sheet
                        Drag::Expand
                    } else if inside && ((dy < 0.0 && self.scroll < self.max_scroll()) || (dy > 0.0 && self.scroll > 0.0)) {
                        self.grab_scroll = self.scroll;
                        Drag::Scroll
                    } else {
                        Drag::Close
                    };
                }
                let out = match self.drag {
                    Drag::Brightness | Drag::Volume => self.slide(x),
                    Drag::Expand => {
                        let base = self.target_height();
                        self.height = (base + (y - self.start.1).max(0.0) * 1.6).min(self.full_height.max(base));
                        NONE
                    }
                    Drag::Scroll => {
                        let step = self.last.1 - y;
                        let max = self.max_scroll();
                        let past = self.scroll < 0.0 || self.scroll > max;
                        self.scroll += step * if past { 0.4 } else { 1.0 };
                        let dt = (ms - self.last_ms).max(1) as f32 / 1000.0;
                        self.velocity = self.velocity * 0.35 + (step / dt).clamp(-3500.0, 3500.0) * 0.65;
                        NONE
                    }
                    Drag::Row(id) => {
                        let dt = (ms - self.last_ms).max(1) as f32 / 1000.0;
                        self.swipe_speed = self.swipe_speed * 0.3 + (x - self.last.0) / dt * 0.7;
                        let popup = self.popup;
                        if let Some(w) = self.rows[0].iter_mut().find(|w| w.id == id) {
                            // one that cannot be cleared only gives a little, then springs back
                            w.x = if popup || w.flags & F_DISMISSIBLE != 0 { dx } else { dx * 0.15 };
                        }
                        NONE
                    }
                    Drag::Page => {
                        let p = self.page as f32 - dx / 374.0;
                        // resist beyond the first and last page
                        self.page_pos = if p < 0.0 { p * 0.25 } else if p > 1.0 { 1.0 + (p - 1.0) * 0.25 } else { p };
                        NONE
                    }
                    Drag::Close if !self.popup => {
                        // less the slack used to tell a swipe from a tap, so it does not jump
                        self.pull = (-dy - 9.0).max(0.0);
                        let dt = (ms - self.last_ms).max(1) as f32 / 1000.0;
                        self.pull_speed = self.pull_speed * 0.3 + (y - self.last.1) / dt * 0.7;
                        NONE
                    }
                    _ => NONE,
                };
                self.last = (x, y);
                self.last_ms = ms;
                out
            }
            UP => {
                let drag = std::mem::replace(&mut self.drag, Drag::Undecided);
                let pressed = self.pressed.take();
                let (dx, dy) = (x - self.start.0, y - self.start.1);
                let pull = std::mem::take(&mut self.pull);
                // a finger that stopped before lifting was not a flick
                let speed = if ms - self.last_ms > 100 { 0.0 } else { self.pull_speed };
                match drag {
                    Drag::Expand if dy > 70.0 => { self.full = true; EXPANDED_FULL }
                    Drag::Row(id) => {
                        let flick = ms - self.last_ms <= 100 && self.swipe_speed.abs() > 600.0 && dx.abs() > 30.0 && self.swipe_speed * dx > 0.0;
                        let popup = self.popup;
                        if let Some(w) = self.rows[0].iter_mut().find(|w| w.id == id) {
                            if (popup || w.flags & F_DISMISSIBLE != 0) && (dx.abs() > 100.0 || flick) { w.fling = dx.signum(); }
                        }
                        NONE
                    }
                    Drag::Page => {
                        if dx < -40.0 { self.page = 1; }
                        if dx > 40.0 { self.page = 0; }
                        NONE
                    }
                    Drag::Scroll => {
                        if ms - self.last_ms > 100 { self.velocity = 0.0; }
                        NONE
                    }
                    // a popup is flicked up to hide it, pulled down to open it out
                    Drag::Close if self.popup && dy < -20.0 => CLOSE,
                    Drag::Close if self.popup && dy > 24.0 => {
                        match self.rows[0].first_mut() {
                            Some(w) if w.expandable() && !w.open => { w.open = true; EXPANDED }
                            _ => NONE,
                        }
                    }
                    // flicked up, or carried far enough and not on its way back down
                    Drag::Close if !self.popup && pull > 20.0 && dy.abs() > dx.abs()
                        && (speed < -450.0 || (pull > (self.height() * 0.25).min(180.0) && speed < 150.0)) => CLOSE,
                    Drag::Undecided if !self.long_fired => pressed.map_or(NONE, |p| self.release(p, x, y)),
                    _ => NONE,
                }
            }
            _ => { self.drag = Drag::Undecided; self.pressed = None; self.pull = 0.0; NONE }
        }
    }

    /// A completed tap on `hit`.
    fn release(&mut self, hit: i32, x: f32, y: f32) -> i32 {
        // ripple on whatever was touched
        let area = if let Some((_, q)) = self.row_at(x, y) {
            Some((q, 22.0))
        } else {
            (0..20).filter(|&i| i < WIDE || page_of(i) == self.page)
                .map(|i| { let mut q = tile_rect(i); q.y -= self.lift(); q })
                .find(|q| q.has(x, y) && (self.wide || y >= HEADER)).filter(|_| self.detail == 0 && self.view != NOTIFICATIONS).map(|q| (q, 24.0))
        };
        if let Some((q, radius)) = area { if hit != EXPANDED { self.ripple = Some((q, x, y, 0.0, radius)); } }
        if hit == EXPANDED {
            if let Some((i, _)) = self.row_at(x, y) {
                let l = self.live();
                self.rows[l][i].open = !self.rows[l][i].open;
                if self.rows[l][i].open && !self.popup {
                    // bring the whole card into view, without pushing its top under the clock
                    let top = self.list_top() + self.rows[l][..i].iter().map(|w| w.h + GAP).sum::<f32>();
                    let end = top + self.rows[l][i].full_height() + GAP;
                    let bottom = if self.full || self.wide { self.full_height } else { self.max_height } - self.footer();
                    let want = (end - bottom).min(top - self.view_top() - 4.0);
                    if want > self.scroll { self.glide = Some(want); }
                }
            }
            return EXPANDED;
        }
        if hit == CLEAR {
            // the rows leave first; Android is told once they are gone
            self.clearing = 0.0;
            self.scroll = 0.0;
            return NONE;
        }
        hit
    }

    pub fn long_press(&mut self) -> i32 {
        let tile = match self.pressed {
            Some(p) if (TILE..TILE + 20).contains(&p) => p - TILE,
            Some(OPEN_WIFI) => 0,
            Some(OPEN_BLUETOOTH) => 1,
            _ => return NONE,
        };
        self.long_fired = true;
        self.pressed = None;
        TILE_LONG + tile
    }

    fn theme(&self) -> Theme {
        let a = 0xff00_0000 | if self.accent != 0 { self.accent & 0x00ff_ffff } else if self.dark { 0xcfbdfe } else { 0x5e4b96 };
        let ink = 0xff1f_1a26;
        let on = if luminance(a) > 0.36 { ink } else { 0xffff_ffff };
        // white and other very pale accents need grey around them to stay visible
        let pale = luminance(a) > 0.8;
        let (back, text, off, card) = if self.dark {
            (0xfa14_1119, 0xfff3_eefa, 0x1cff_ffff, 0xff25_202e)
        } else if pale {
            (0xfadf_dde3, ink, 0x1700_0000, 0xffef_eef2)
        } else {
            (0xfaec_e2ee, ink, 0xb4ff_ffff, 0xfffd_f9ff)
        };
        let chip = if pale { 0xffe4_e1e8 } else { mix(a, 0xffff_ffff, 0.72) };
        // for thin things drawn straight on a card
        let mark = if pale && !self.dark { ink } else { a };
        Theme { back, text, dim: alpha(text, 0.68), off, card, accent: a, on, chip, chip_fg: ink, mark }
    }

    /// Fade and rise for the `k`th group of the entrance animation.
    fn enter(&self, o: &mut Out, k: usize) {
        let t = out_cubic((self.since_open - k as f32 * 0.035) / 0.32);
        o.alpha = t;
        o.dy = (1.0 - t) * 22.0;
        o.dx = 0.0;
    }

    /// The drawing commands for the current moment.
    pub fn frame(&self) -> Vec<i32> {
        let t = self.theme();
        let mut o = Out { v: Vec::with_capacity(1200), dx: 0.0, dy: 0.0, alpha: 1.0 };
        let h = self.height();
        if self.popup {
            if self.attached {
                o.rect(r(0.0, 0.0, 390.0, h), [0.0, 0.0, 32.0, 32.0], t.back | 0xff00_0000);
                o.round(r(175.0, h - 13.0, 40.0, 5.0), 2.5, alpha(t.text, 0.55));
            }
            if let Some(w) = self.rows[0].first() {
                let q = r(16.0 + w.x, self.list_top(), 358.0, w.h);
                o.alpha = 1.0 - (w.x.abs() / 420.0).min(1.0) * 0.7;
                for k in 1..if self.attached { 1 } else { 4 } {
                    let g = k as f32 * 2.0;
                    o.round(r(q.x - g, q.y - g + 3.0, q.w + 2.0 * g, q.h + 2.0 * g), 22.0 + g, 0x1400_0000);
                }
                self.draw_row(&mut o, &t, 0, 0, w, q);
            }
            return o.v;
        }
        // corners square off as the sheet reaches the bottom of the screen
        let radius = if self.full { (self.full_height - h).clamp(0.0, 32.0) } else { 32.0 };
        o.rect(r(0.0, 0.0, self.width(), h), [0.0, 0.0, radius, radius], t.back);
        o.clip(r(0.0, 0.0, self.width(), h), 0.0);

        self.enter(&mut o, 0);
        o.text(PANEL_TEXT, 22.0, 46.0, 34.0, t.text, false, 180.0, 0, 1);
        o.text(PANEL_TEXT + 1, 23.0, 67.0, 13.0, t.dim, true, 180.0, 0, 1);
        o.text(PANEL_TEXT + 2, 368.0, 42.0, 14.0, t.text, true, 100.0, 2, 1);
        o.text(PANEL_TEXT + 3, 368.0, 67.0, 12.0, t.dim, false, 150.0, 2, 1);

        let d = self.detail_t;
        if d < 0.996 { self.draw_main(&mut o, &t, 1.0 - d, -70.0 * d); }
        if d > 0.004 { self.draw_detail(&mut o, &t, d, 70.0 * (1.0 - d)); }

        o.alpha = 1.0; o.dx = 0.0; o.dy = 0.0;
        if let Some((q, x, y, age, radius)) = self.ripple {
            let k = age / 0.45;
            let size = 20.0 + out_cubic(k) * q.w.max(q.h) * 1.4;
            o.clip(q, radius);
            o.round(r(x - size / 2.0, y - size / 2.0, size, size), size / 2.0, alpha(t.text, 0.16 * (1.0 - k)));
            o.restore();
        }
        o.round(r(self.width() / 2.0 - 20.0, h - 13.0, 40.0, 5.0), 2.5, alpha(t.text, 0.55));
        o.restore();
        o.v
    }

    fn draw_main(&self, o: &mut Out, t: &Theme, fade: f32, shift: f32) {
        o.clip(r(0.0, HEADER, self.width(), self.height() - HEADER - 20.0), 0.0);
        let lift = self.lift();
        let section = |o: &mut Out, k: usize| { self.enter(o, k); o.alpha *= fade; o.dx += shift; o.dy -= lift; };

        if self.view == NOTIFICATIONS {
            section(o, 1);
            o.dy += lift;
            self.draw_rows(o, t, 0);
            if !self.rows[0].is_empty() {
                let q = r(140.0, self.height() - 64.0, 110.0, 42.0);
                o.round(q.inset(self.press[20] * 3.0), 21.0, t.off);
                o.text(22, 195.0, q.y + 26.0, 13.0, t.text, true, 90.0, 1, 1);
            }
            o.restore();
            return;
        }
        // split sliders: brightness and volume
        section(o, 1);
        for (q, value, icon) in [(BRIGHT, self.shown[0], 20), (VOL, self.shown[1], 21)] {
            let split = q.x + (q.w * value).clamp(20.0, q.w - 20.0);
            let (ty, th) = (q.y + 5.0, q.h - 10.0);
            o.rect(r(q.x, ty, split - q.x - 6.0, th), [14.0, 4.0, 4.0, 14.0], t.accent);
            o.rect(r(split + 6.0, ty, q.x + q.w - split - 6.0, th), [4.0, 14.0, 14.0, 4.0], t.off);
            o.round(r(split - 2.0, q.y, 4.0, q.h), 2.0, t.accent);
            let col = if split > 340.0 { t.on } else { t.text };
            o.icon(icon, 342.0, q.y + q.h / 2.0 - 10.0, 20.0, col, false);
        }

        for i in 0..WIDE {
            section(o, 2 + i / 2);
            self.draw_tile(o, t, i, 0.0);
        }
        // the small tiles slide sideways between the two pages
        section(o, 4);
        o.clip(r(0.0, SMALL_Y - 6.0, 390.0, 140.0), 0.0);
        for i in WIDE..20 {
            let offset = (page_of(i) as f32 - self.page_pos) * 382.0;
            if offset.abs() < 382.0 { self.draw_tile(o, t, i, offset); }
        }
        o.restore();
        let p = self.page_pos.clamp(0.0, 1.0);
        for k in 0..2 {
            let here = 1.0 - (p - k as f32).abs();
            let w = 7.0 + 9.0 * here;
            let x = if k == 0 { 181.0 } else { 181.0 + 7.0 + 9.0 * (1.0 - p) + 6.0 };
            o.round(r(x, BUTTONS_Y - 12.0, w, 7.0), 3.5, mix(t.off, t.text, here));
        }

        section(o, 5);
        if self.view == ALL && !self.rows[0].is_empty() {
            let q = CLEAR_BTN.inset(self.press[20] * 3.0);
            o.round(q, 21.0, t.off);
            o.text(22, CLEAR_BTN.x + 55.0, BUTTONS_Y + 26.0, 13.0, t.text, true, 90.0, 1, 1);
        }
        for (q, icon, filled, slot) in [(EDIT_BTN, 24, true, 21), (SETTINGS_BTN, 25, false, 22), (POWER_BTN, 26, false, 23), (RECENTS_BTN, 34, false, 27)] {
            let power = icon == 26;
            o.round(q.inset(self.press[slot] * 3.0), 21.0, if power { t.accent } else { t.off });
            o.icon(icon, q.x + 11.0, q.y + 11.0, 20.0, if power { t.on } else { t.text }, filled);
        }

        // in landscape what follows lives in the right column, which scrolls on its own
        let wide = self.wide;
        if wide { o.restore(); o.clip(r(390.0, 0.0, 390.0, self.height() - 20.0), 0.0); }
        if self.media_t > 0.01 {
            section(o, 6);
            if wide { o.dx += 390.0; o.dy += self.media_top() - MEDIA_Y - self.scroll; }
            o.alpha *= self.media_t;
            let card = r(16.0, MEDIA_Y, 358.0, MEDIA_H);
            let (dark, mid) = (mix(t.accent, 0xff00_0000, 0.72), mix(t.accent, 0xff00_0000, 0.35));
            o.gradient(card, 26.0, dark, mid);
            // the cover fills the card, darkened so the words stay readable
            o.image(0, card, 26.0, 1.0);
            o.round(card, 26.0, 0x8c00_0000);
            let white = 0xffff_ffff;
            o.text(PANEL_TEXT + 8, 34.0, MEDIA_Y + 24.0, 11.0, 0xccff_ffff, true, 200.0, 0, 1);
            o.text(PANEL_TEXT + 6, 34.0, MEDIA_Y + 56.0, 16.0, white, true, 176.0, 0, 1);
            o.text(PANEL_TEXT + 7, 34.0, MEDIA_Y + 78.0, 12.0, 0xccff_ffff, false, 176.0, 0, 1);
            let y = MEDIA_Y + 62.0;
            o.icon(27, 232.0 - self.press[24] * 3.0, y, 20.0, white, true);
            o.icon(28, 278.0 + self.press[25] * 3.0, y, 20.0, white, true);
            let play = r(314.0, MEDIA_Y + 48.0, 48.0, 48.0).inset(self.press[26] * 3.0);
            o.round(play, 24.0 - 9.0 * self.play_t, mix(t.accent, white, 0.65));
            let icon = if self.play_t > 0.5 { 30 } else { 29 };
            o.icon(icon, play.x + play.w / 2.0 - 11.0, play.y + play.h / 2.0 - 11.0, 22.0, t.chip_fg, true);
            o.round(r(34.0, MEDIA_Y + 102.0, 322.0, 3.0), 1.5, 0x55ff_ffff);
            o.round(r(34.0, MEDIA_Y + 102.0, 322.0 * self.progress.clamp(0.0, 1.0), 3.0), 1.5, white);
        }

        section(o, 7);
        o.dy += lift;
        if wide { o.dx += 390.0; }
        if self.view == ALL { self.draw_rows(o, t, 0); }
        o.restore();
    }

    fn draw_tile(&self, o: &mut Out, t: &Theme, i: usize, offset: f32) {
        let mut base = tile_rect(i);
        base.x += offset;
        let q = base.inset(self.press[i] * 4.0);
        let a = self.anim[i].clamp(0.0, 1.0);
        let wide = i < WIDE;
        let full = i == 0 || !wide;
        let radius = q.h / 2.0 + (18.0 - q.h / 2.0) * a;
        o.round(q, radius, if full { mix(t.off, t.accent, a) } else { t.off });
        let fg = if full { mix(t.text, t.on, a) } else { t.text };
        if wide {
            let chip = r(q.x + 10.0, q.y + (q.h - 42.0) / 2.0, 42.0, 42.0);
            let chip_on = if i == 0 { t.chip } else { t.accent };
            let icon_on = if i == 0 { t.chip_fg } else { t.on };
            if a > 0.01 { o.round(chip, 21.0 - 8.0 * a, alpha(chip_on, a)); }
            let ic = mix(fg, icon_on, a);
            o.icon(i, chip.x + 10.0, chip.y + 10.0, 22.0, ic, false);
            if i == 0 && self.no_internet { o.icon(22, chip.x + 10.0, chip.y + 10.0, 22.0, ic, false); }
            let title = if i == 0 && self.has_ssid { PANEL_TEXT + 4 } else { i as i32 };
            let sub = if i == 0 { PANEL_TEXT + 3 } else if (self.mask >> i) & 1 == 1 { 20 } else { 21 };
            let tx = q.x + 62.0;
            let room = q.x + q.w - tx - if i < 2 { 20.0 } else { 8.0 };
            o.text(title, tx, q.y + q.h / 2.0 - 3.0, 13.0, fg, true, room, 0, 1);
            o.text(sub, tx, q.y + q.h / 2.0 + 14.0, 12.0, alpha(fg, 0.8), false, room, 0, 1);
            if i < 2 { o.icon(23, q.x + q.w - 20.0, q.y + q.h / 2.0 - 7.0, 14.0, fg, false); }
        } else {
            o.icon(i, q.x + q.w / 2.0 - 11.0, q.y + 10.0, 22.0, fg, false);
            o.text(i as i32, q.x + q.w / 2.0, q.y + q.h - 11.0, 10.0, fg, false, q.w - 8.0, 1, 1);
        }
    }

    fn draw_detail(&self, o: &mut Out, t: &Theme, fade: f32, shift: f32) {
        let middle = if self.wide { 195.0 } else { 0.0 };
        o.alpha = fade; o.dx = shift + middle; o.dy = 0.0;
        o.text(PANEL_TEXT + 5, 22.0, 106.0, 22.0, t.text, true, 260.0, 0, 1);
        let k = self.knob;
        o.round(TOGGLE, 17.0, mix(t.off, t.accent, k));
        o.round(r(TOGGLE.x + 4.0 + 26.0 * k, TOGGLE.y + 4.0, 26.0, 26.0), 13.0, mix(t.text, t.on, k));
        self.draw_rows(o, t, 1);
        let more = self.more_btn();
        o.round(more.inset(self.press[20] * 3.0), 21.0, t.off);
        o.text(23, more.x + more.w / 2.0, more.y + 26.0, 13.0, t.text, true, 120.0, 1, 1);
        let done = self.done_btn();
        o.round(done.inset(self.press[21] * 3.0), 21.0, t.accent);
        o.text(24, done.x + done.w / 2.0, done.y + 26.0, 13.0, t.on, true, 70.0, 1, 1);
    }

    fn draw_rows(&self, o: &mut Out, t: &Theme, list: usize) {
        let (ax, ay, aa) = (o.dx, o.dy, o.alpha);
        let live = list == self.live();
        let first = if list == 1 { DETAIL_TOP } else { self.rows_start() };
        let top = if list == 1 { DETAIL_TOP } else if self.wide { 0.0 } else { HEADER };
        let footer = if list == 1 || self.view == NOTIFICATIONS { 74.0 } else { 26.0 };
        let bottom = (self.height() - footer).max(top);
        let scrolled = if list == 0 { if !self.wide { self.lift() } else if live { self.scroll } else { self.saved } }
            else if live { self.scroll } else { 0.0 };
        o.clip(r(0.0, top, 390.0, bottom - top), 0.0);
        if self.rows[list].is_empty() && list == 0 {
            o.text(26, 195.0, first - scrolled + 26.0, 13.0, t.dim, false, 260.0, 1, 1);
        }
        let mut y = first - scrolled;
        for (i, w) in self.rows[list].iter().enumerate() {
            let next = y + w.h + GAP;
            if next > top && y < bottom && w.h > 4.0 {
                let shown = out_cubic(w.appear);
                o.alpha = aa * shown * (1.0 - (w.x.abs() / 420.0).min(1.0) * 0.7);
                o.dx = ax + w.x;
                o.dy = ay + (1.0 - shown) * 26.0;
                self.draw_row(o, t, list, i, w, r(16.0, y, 358.0, w.h));
            }
            y = next;
        }
        o.restore();
        o.dx = ax; o.dy = ay; o.alpha = aa;
    }

    fn draw_row(&self, o: &mut Out, t: &Theme, list: usize, i: usize, w: &Row, q: R) {
        let lit = list == 1 && w.flags & F_HIGHLIGHT != 0;
        let press = if list == self.live() && self.pressed == Some(ROW + i as i32) { 2.0 } else { 0.0 };
        let q = q.inset(press);
        let bg = if lit { t.chip } else { t.card };
        let ink = if lit { t.chip_fg } else { t.text };
        let dim = alpha(ink, 0.68);
        let field = |f: i32| ROW_TEXT + (list as i32) * 1000 + (i as i32) * 16 + f;
        let image = |k: i32| ROW_IMAGE + (i as i32) * 4 + k;
        o.round(q, 22.0, bg);
        o.clip(q, 22.0);
        if w.simple() {
            o.text(field(2), q.x + 18.0, q.y + 26.0, 14.0, ink, true, 322.0, 0, 1);
            o.text(field(3), q.x + 18.0, q.y + 46.0, 12.0, dim, false, 322.0, 0, 1);
            o.restore();
            return;
        }
        o.image(image(0), r(q.x + 16.0, q.y + 12.0, 18.0, 18.0), 5.0, 1.0);
        o.text(field(0), q.x + 42.0, q.y + 25.0, 11.0, dim, true, 180.0, 0, 1);
        let right = if w.expandable() { q.x + q.w - 46.0 } else { q.x + q.w - 16.0 };
        o.text(field(1), right, q.y + 25.0, 11.0, dim, false, 70.0, 2, 1);
        if w.expandable() {
            let c = r(q.x + q.w - 38.0, q.y + 10.0, 26.0, 22.0);
            o.round(c, 11.0, alpha(ink, 0.10));
            o.icon(if w.open { 32 } else { 31 }, c.x + 5.0, c.y + 3.0, 16.0, ink, false);
        }
        let side = w.flags & F_LARGE_ICON != 0;
        let room = if side { 270.0 } else { 326.0 };
        if side { o.image(image(1), r(q.x + q.w - 56.0, q.y + 38.0, 40.0, 40.0), 20.0, 1.0); }
        o.text(field(2), q.x + 16.0, q.y + 48.0, 14.0, ink, true, room, 0, 1);
        let lines = if w.open { w.lines().max(1.0) as i32 } else { 1 };
        o.text(field(3), q.x + 16.0, q.y + 68.0, 13.0, dim, false, room, 0, lines);
        let mut below = q.y + 56.0 + if w.open { w.lines() * 18.0 } else { 18.0 };
        if let Some(p) = w.progress() {
            o.round(r(q.x + 16.0, below + 6.0, 326.0, 5.0), 2.5, alpha(ink, 0.15));
            o.round(r(q.x + 16.0, below + 6.0, 326.0 * p.min(1.0), 5.0), 2.5, t.mark);
            below += 14.0;
        }
        // the extras are revealed as the card grows
        let reveal = if w.open { ((w.h - 82.0) / (w.full_height() - 82.0).max(1.0)).clamp(0.0, 1.0) } else { 0.0 };
        if reveal > 0.0 {
            let keep = o.alpha;
            o.alpha *= reveal;
            if w.flags & F_PICTURE != 0 {
                o.image(image(2), r(q.x + 12.0, below + 10.0, 334.0, 164.0), 16.0, 1.0);
            }
            let n = w.buttons();
            for k in 0..n {
                let bw = (q.w - 24.0) / n as f32;
                let b = r(q.x + 12.0 + k as f32 * bw + 3.0, q.y + q.h - 42.0, bw - 6.0, 32.0);
                o.round(b, 16.0, alpha(t.mark, 0.14));
                o.text(field(4 + k as i32), b.x + b.w / 2.0, b.y + 21.0, 12.0, ink, true, b.w - 12.0, 1, 1);
            }
            o.alpha = keep;
        }
        o.restore();
    }
}

fn press_slot(hit: i32) -> Option<usize> {
    Some(match hit {
        h if (TILE..TILE + 20).contains(&h) => (h - TILE) as usize,
        OPEN_WIFI => 0,
        OPEN_BLUETOOTH => 1,
        CLEAR | DETAIL_MORE => 20,
        EDIT | DETAIL_DONE => 21,
        SETTINGS => 22,
        POWER => 23,
        PREV => 24,
        NEXT => 25,
        PLAY => 26,
        RECENTS => 27,
        _ => return None,
    })
}

/// Every icon as path commands, so Android can build each one once:
/// count, then for each icon its length followed by verb + coordinates
/// (0 move, 1 line, 2 quad, 3 cubic, 4 close).
pub fn icon_data() -> Vec<i32> {
    use svgtypes::{SimplePathSegment as S, SimplifyingPathParser};
    let mut out = vec![ICONS.len() as i32];
    for d in ICONS {
        let mut one = Vec::new();
        for seg in SimplifyingPathParser::from(d).flatten() {
            let (verb, points): (i32, Vec<f64>) = match seg {
                S::MoveTo { x, y } => (0, vec![x, y]),
                S::LineTo { x, y } => (1, vec![x, y]),
                S::Quadratic { x1, y1, x, y } => (2, vec![x1, y1, x, y]),
                S::CurveTo { x1, y1, x2, y2, x, y } => (3, vec![x1, y1, x2, y2, x, y]),
                S::ClosePath => (4, vec![]),
            };
            one.push(verb);
            one.extend(points.iter().map(|&v| (v as f32).to_bits() as i32));
        }
        out.push(one.len() as i32);
        out.extend(one);
    }
    out
}

#[cfg(test)]
mod tests;
