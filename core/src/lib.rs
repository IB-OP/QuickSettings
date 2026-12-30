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
/// + slider: brightness, media, call, ring, notification, alarm
pub const SLIDER: i32 = 10;
pub const PLAY: i32 = 50;
pub const PREV: i32 = 51;
pub const NEXT: i32 = 52;
pub const SETTINGS: i32 = 60;
pub const POWER: i32 = 61;
pub const EDIT: i32 = 62;
pub const CLEAR: i32 = 63;
pub const OPEN_WIFI: i32 = 70;
pub const OPEN_BLUETOOTH: i32 = 71;
pub const DETAIL_TOGGLE: i32 = 72;
pub const DETAIL_MORE: i32 = 73;
pub const DETAIL_DONE: i32 = 74;
/// Handled inside the engine; Android only needs it for a haptic tick.
pub const EXPANDED: i32 = 80;
/// The sheet was pulled out to full screen; Android only needs it for a haptic tick.
pub const EXPANDED_FULL: i32 = 81;
/// The arrow beside the media slider; also handled inside.
pub const VOLUMES: i32 = 82;
pub const DONE: i32 = 98;
pub const CLOSE: i32 = 99;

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
/// time, date, battery, status, wifi name, list title, song, artist, player, "Playing x on", output
pub const PANEL_TEXT: i32 = 1000;
pub const ROW_TEXT: i32 = 2000; // + list * 1000 + row * 16 + field: app, time, title, text, button 1..3
pub const ROW_IMAGE: i32 = 10; // + row * 4 + (app icon, large icon, picture)

/// Order must match Controls.java. Tiles 0..4 are wide, then two pages of eight.
pub const STRINGS: [&str; 36] = [
    "Internet", "Bluetooth", "Do Not Disturb", "Quick Share",
    "Torch", "Cast", "Alarm", "Airplane", "Rotate", "Screenshot", "Hotspot", "Location",
    "Data", "Saver", "Dark", "Sound", "NFC", "Camera", "Lock", "Data saver",
    "On", "Off", "Clear all", "More settings", "Done", "Notifications", "No new notifications", "Now playing",
    "Brightness", "Media", "Call", "Ring", "Notification", "Alarm", "Unavailable because ring is muted", "Settings",
];
const WIDE: usize = 4;

pub const ICONS: [&str; 39] = [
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
    "M4 15v-3a8 8 0 0 1 16 0v3M4 14h3v6H5l-1-1zM20 14h-3v6h2l1-1z", // 35 headphones
    "M9 4h6v16H9zM5 8v8M19 8v8M2 10v4M22 10v4", // 36 vibrate
    "M5 4h4l2 5-2.5 1.5a11 11 0 0 0 5 5L15 13l5 2v4a1 1 0 0 1-1 1A15 15 0 0 1 4 5a1 1 0 0 1 1-1z", // 37 handset
    "M9 18V5l10-2v13M9 18a3 3 0 1 1-6 0a3 3 0 0 1 6 0M19 16a3 3 0 1 1-6 0a3 3 0 0 1 6 0", // 38 music
];

#[derive(Clone, Copy, Debug)]
pub struct R { pub x: f32, pub y: f32, pub w: f32, pub h: f32 }
impl R {
    fn has(&self, x: f32, y: f32) -> bool { x >= self.x && x <= self.x + self.w && y >= self.y && y <= self.y + self.h }
    fn inset(&self, d: f32) -> R { R { x: self.x + d, y: self.y + d * 0.6, w: self.w - 2.0 * d, h: self.h - 1.2 * d } }
    fn down(&self, d: f32) -> R { R { y: self.y + d, ..*self } }
}
fn r(x: f32, y: f32, w: f32, h: f32) -> R { R { x, y, w, h } }

const MEDIA_H: f32 = 116.0;
const GAP: f32 = 8.0;
/// Title and switch above the Wi-Fi or Bluetooth list.
const DETAIL_HEAD: f32 = 56.0;
/// "Notifications" and "Clear all" above the cards.
const NOTES_HEAD: f32 = 38.0;
const TOGGLE: R = R { x: 310.0, y: 8.0, w: 60.0, h: 34.0 };
const CLEAR_W: f32 = 92.0;
const PRESSES: usize = 30;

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

struct Theme { back: u32, text: u32, dim: u32, off: u32, track: u32, card: u32, accent: u32, on: u32, chip: u32, chip_fg: u32, mark: u32 }

#[derive(Clone, Copy, PartialEq, Debug)]
enum Drag { Undecided, Slide(usize), Scroll(usize), Page, Row(i32), Expand, Close }

/// Moves `v` a share of the way to `t`; true while it is still on the way.
fn ease(v: &mut f32, t: f32, dt: f32, speed: f32, slack: f32) -> bool {
    let d = t - *v;
    if d.abs() <= slack { *v = t; return false; }
    *v += d * (1.0 - (-speed * dt).exp());
    true
}
fn out_cubic(t: f32) -> f32 { 1.0 - (1.0 - t.clamp(0.0, 1.0)).powi(3) }

pub struct Panel {
    /// a single card for a new notification instead of the whole panel
    pub popup: bool,
    /// popup joined to the top and sides of the screen, `inset` being the status bar it covers
    pub attached: bool,
    pub inset: f32,
    /// how wide the popup's window is; more than 390 on a phone on its side
    pub popup_width: f32,
    /// covers the whole screen
    pub full: bool,
    /// landscape: controls on the left, music and notifications on the right
    pub wide: bool,
    pub full_height: f32,
    /// ALL, NOTIFICATIONS or CONTROLS
    pub view: i32,
    pub mask: u32,
    /// brightness, media, call, ring, notification, alarm; 0..1
    pub levels: [f32; 6],
    pub ring_muted: bool,
    /// the window behind is blurred, so the sheet may be more see-through
    pub blurred: bool,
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
    /// the other volume sliders are showing
    pub volumes: bool,
    detail: i32,
    list_kind: i32,
    rows: [Vec<Row>; 2],
    loaded: [bool; 2],
    /// 0: music and notifications (and, upright, the controls), 1: controls in landscape, 2: the open list
    scroll: [f32; 3],
    /// the region a flick is still moving
    flying: usize,
    /// scroll position being glided to, so that an opened card ends up on screen
    glide: Option<f32>,
    velocity: f32,
    events: Vec<i32>,
    // animation state
    anim: [f32; 20],
    press: [f32; PRESSES],
    pressed: Option<i32>,
    page_pos: f32,
    detail_t: f32,
    volumes_t: f32,
    knob: f32,
    play_t: f32,
    media_t: f32,
    shown: [f32; 6],
    height: f32,
    since_open: f32,
    ripple: Option<(R, f32, f32, f32, f32)>,
    clearing: f32,
    // gesture
    drag: Drag,
    slider: Option<usize>,
    start: (f32, f32),
    last: (f32, f32),
    last_ms: i64,
    long_fired: bool,
    /// how far an upward swipe has carried the sheet, and how fast the finger is going
    pull: f32,
    pull_speed: f32,
    swipe_speed: f32,
}

impl Default for Panel {
    fn default() -> Panel {
        Panel {
            popup: false, attached: false, inset: 0.0, popup_width: 390.0,
            full: false, wide: false, full_height: 860.0, view: ALL, mask: 0, levels: [0.5; 6], ring_muted: false, blurred: false,
            progress: 0.0, playing: false, has_media: false, dark: false, no_internet: false, has_ssid: false, accent: 0,
            max_height: 760.0, page: 0, detail_on: false, volumes: false, detail: 0, list_kind: 1, rows: [Vec::new(), Vec::new()],
            loaded: [false; 2], scroll: [0.0; 3], flying: 0, glide: None, velocity: 0.0, events: Vec::new(), anim: [0.0; 20],
            press: [0.0; PRESSES], pressed: None, page_pos: 0.0, detail_t: 0.0, volumes_t: 0.0, knob: 0.0, play_t: 0.0, media_t: 0.0,
            shown: [0.5; 6], height: 0.0, since_open: 10.0, ripple: None, clearing: -1.0, drag: Drag::Undecided, slider: None,
            start: (0.0, 0.0), last: (0.0, 0.0), last_ms: 0, long_fired: false, pull: 0.0, pull_speed: 0.0, swipe_speed: 0.0,
        }
    }
}

impl Panel {
    /// Takes the toggle states; `snap` jumps straight there, used just before the sheet appears.
    pub fn set_state(&mut self, mask: u32, snap: bool) {
        self.mask = mask;
        if snap {
            for i in 0..20 { self.anim[i] = ((mask >> i) & 1) as f32; }
            self.shown = self.levels;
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
    /// The sheet's colour with nothing showing through.
    pub fn backing(&self) -> u32 { self.theme().back | 0xff00_0000 }

    pub fn set_detail(&mut self, kind: i32) {
        if kind != self.detail {
            self.scroll[2] = 0.0;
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

    // ---- where things are

    pub fn width(&self) -> f32 {
        if self.popup { self.popup_width.max(390.0) } else if self.wide { 780.0 } else { 390.0 }
    }
    /// Bottom of the fixed line with the time.
    fn top(&self) -> f32 {
        if self.popup { 6.0 + if self.attached { self.inset } else { 0.0 } } else if self.wide { 46.0 } else { 74.0 }
    }
    fn footer(&self) -> f32 {
        if self.popup { if self.attached { 22.0 } else { 4.0 } } else if self.wide { 62.0 } else { 70.0 }
    }
    fn bottom(&self) -> f32 { (self.height() - self.footer()).max(self.top()) }
    /// Height of one slider with its name.
    fn block(&self) -> f32 { if self.wide { 62.0 } else { 74.0 } }
    fn thick(&self) -> f32 { if self.wide { 38.0 } else { 46.0 } }
    fn pitch(&self) -> f32 { if self.wide { 58.0 } else { 66.0 } }
    fn note(&self) -> f32 { if self.ring_muted { 20.0 } else { 0.0 } }
    /// Room the four extra volume sliders take.
    fn extra(&self) -> f32 { 4.0 * self.block() + self.note() }

    /// The track of a slider, within its column and before scrolling.
    pub fn track(&self, i: usize) -> R {
        let mut y = i as f32 * self.block();
        if i == 5 { y += self.note(); }
        r(16.0, y + if self.wide { 18.0 } else { 20.0 }, if i == 1 { 308.0 } else { 358.0 }, self.thick())
    }
    fn arrow(&self) -> R { let t = self.track(1); r(332.0, t.y, 42.0, t.h) }
    fn tiles_top(&self, open: f32) -> f32 { 2.0 * self.block() + open * self.extra() + 8.0 }
    fn controls_height(&self, open: f32) -> f32 {
        if self.view == NOTIFICATIONS { 0.0 } else { self.tiles_top(open) + 4.0 * self.pitch() + 22.0 }
    }
    /// A tile within its column, before scrolling.
    pub fn tile(&self, i: usize) -> R {
        let col = (358.0 - 24.0) / 4.0;
        let (c, row, span) = if i < WIDE { ((i % 2) * 2, i / 2, 2) } else { ((i - WIDE) % 4, 2 + ((i - WIDE) % 8) / 4, 1) };
        r(16.0 + c as f32 * (col + 8.0), self.tiles_top(self.volumes_t) + row as f32 * self.pitch(),
            col * span as f32 + 8.0 * (span - 1) as f32, self.pitch() - 6.0)
    }

    /// The scrolling area a point across the sheet belongs to.
    fn region(&self, x: f32) -> usize {
        if self.detail != 0 { 2 } else if self.wide && x < 390.0 { 1 } else { 0 }
    }
    fn left(&self, region: usize) -> f32 {
        match region { 0 if self.wide => 390.0, 2 if self.wide => 195.0, _ => 0.0 }
    }
    fn has_controls(&self, region: usize) -> bool {
        self.view != NOTIFICATIONS && region == if self.wide { 1 } else { 0 }
    }
    fn media_top(&self, open: f32) -> f32 { if self.wide { 0.0 } else { self.controls_height(open) } }
    fn rows_top(&self) -> f32 { self.media_top(self.volumes_t) + self.media_t * (MEDIA_H + 10.0) + NOTES_HEAD }
    fn list(&self) -> usize { (self.detail != 0) as usize }
    /// Screen position of the first row of the list that is showing.
    fn list_start(&self) -> f32 {
        if self.popup { return self.top(); }
        if self.detail != 0 { self.top() + DETAIL_HEAD - self.scroll[2] } else { self.top() + self.rows_top() - self.scroll[0] }
    }
    fn rows_height(&self, list: usize) -> f32 { self.rows[list].iter().map(|w| w.h + GAP).sum() }
    /// How tall a region's contents are now, or once everything has settled.
    fn content(&self, region: usize, settled: bool) -> f32 {
        let open = if settled { self.volumes as i32 as f32 } else { self.volumes_t };
        let rows = |list: usize| if !settled { self.rows_height(list) } else {
            self.rows[list].iter().filter(|w| w.gone == 0.0).map(|w| w.full_height() + GAP).sum()
        };
        match region {
            1 => self.controls_height(open),
            2 => DETAIL_HEAD + rows(1).max(60.0),
            _ => {
                let media = if settled { self.has_media as i32 as f32 } else { self.media_t } * (MEDIA_H + 10.0);
                let notes = if self.view == CONTROLS { 0.0 } else { NOTES_HEAD + rows(0).max(40.0) };
                self.media_top(open) + media + notes
            }
        }
    }
    /// The sheet never grows past max_height, so part of the screen stays free.
    fn target_height(&self) -> f32 {
        if self.popup {
            let cards: f32 = self.rows[0].iter().filter(|w| w.gone == 0.0).map(|w| w.full_height() + GAP).sum();
            let h = self.top() + cards + self.footer();
            // joined to the edges it has to be tall enough to cover the system's own banner underneath
            // Android's banner is a little taller, in our units, on a phone on its side
            let least = self.inset + if self.width() > 390.0 { 196.0 } else { 168.0 };
            return if self.attached { h.max(least) } else { h };
        }
        if self.full || self.wide { return self.full_height; }
        let region = if self.detail != 0 { 2 } else { 0 };
        (self.top() + self.content(region, true) + self.footer()).min(self.max_height)
    }
    pub fn height(&self) -> f32 { if self.height > 0.0 { self.height } else { self.target_height() } }
    fn max_scroll(&self, region: usize) -> f32 { (self.content(region, false) - (self.bottom() - self.top())).max(0.0) }

    /// Rows of the list on screen as (index, rectangle).
    pub fn visible_rows(&self) -> Vec<(usize, R)> {
        if self.detail == 0 && self.view == CONTROLS { return Vec::new(); }
        let (top, bottom) = (self.top(), self.bottom());
        let x = if self.popup { (self.width() - 358.0) / 2.0 } else { self.left(if self.detail != 0 { 2 } else { 0 }) + 16.0 };
        let mut y = self.list_start();
        let mut out = Vec::new();
        for (i, w) in self.rows[self.list()].iter().enumerate() {
            if y + w.h > top && y < bottom { out.push((i, r(x + w.x, y, 358.0, w.h))); }
            y += w.h + GAP;
        }
        out
    }
    fn row_at(&self, x: f32, y: f32) -> Option<(usize, R)> {
        if y < self.top() || y > self.bottom() { return None; }
        self.visible_rows().into_iter().find(|(_, q)| q.has(x, y))
    }

    // fixed buttons
    fn output_btn(&self) -> R { let s = if self.wide { 38.0 } else { 48.0 }; r(self.width() - 16.0 - s, if self.wide { 5.0 } else { 14.0 }, s, s) }
    fn foot(&self, x: f32, w: f32) -> R { r(x, self.height() - self.footer() + 6.0, w, 42.0) }
    fn settings_btn(&self) -> R { self.foot(16.0, 104.0) }
    fn edit_btn(&self) -> R { self.foot(132.0, 42.0) }
    fn power_btn(&self) -> R { self.foot(182.0, 42.0) }
    fn more_btn(&self) -> R { self.foot(16.0, 140.0) }
    fn done_btn(&self) -> R { self.foot(self.width() - 106.0, 90.0) }

    /// The next thing Android has to do now that an animation has finished, or NONE.
    pub fn next_event(&mut self) -> i32 { if self.events.is_empty() { NONE } else { self.events.remove(0) } }

    /// Advances every animation by `dt` seconds; true while something is still moving.
    pub fn tick(&mut self, dt: f32) -> bool {
        let mut moving = false;
        for i in 0..20 {
            let t = ((self.mask >> i) & 1) as f32;
            moving |= ease(&mut self.anim[i], t, dt, 14.0, 0.005);
        }
        let held = if self.pressed == Some(OPEN_BLUETOOTH) && self.start.1 < self.top() { Some(28) } else { self.pressed.and_then(press_slot) };
        for i in 0..PRESSES {
            moving |= ease(&mut self.press[i], if held == Some(i) { 1.0 } else { 0.0 }, dt, 22.0, 0.01);
        }
        if self.drag != Drag::Page { moving |= ease(&mut self.page_pos, self.page as f32, dt, 13.0, 0.002); }
        moving |= ease(&mut self.detail_t, (self.detail != 0) as i32 as f32, dt, 13.0, 0.004);
        moving |= ease(&mut self.volumes_t, self.volumes as i32 as f32, dt, 14.0, 0.004);
        moving |= ease(&mut self.knob, self.detail_on as i32 as f32, dt, 18.0, 0.005);
        moving |= ease(&mut self.play_t, self.playing as i32 as f32, dt, 14.0, 0.005);
        moving |= ease(&mut self.media_t, self.has_media as i32 as f32, dt, 12.0, 0.004);
        for k in 0..6 {
            let dragging = self.drag == Drag::Slide(k);
            moving |= ease(&mut self.shown[k], self.levels[k], dt, if dragging { 60.0 } else { 12.0 }, 0.002);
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

        let target = self.target_height();
        if self.height <= 0.0 { self.height = target; }
        // while being pulled it follows the finger instead
        if self.drag != Drag::Expand { moving |= ease(&mut self.height, target, dt, 15.0, 0.6); }

        for region in 0..3 {
            if self.drag == Drag::Scroll(region) { continue; }
            let max = self.max_scroll(region);
            if region == self.flying && self.velocity.abs() > 8.0 {
                self.scroll[region] += self.velocity * dt;
                // much more friction once past either end
                let friction = if self.scroll[region] < 0.0 || self.scroll[region] > max { 22.0 } else { 3.2 };
                self.velocity *= (-friction * dt).exp();
                moving = true;
            } else {
                if region == self.flying { self.velocity = 0.0; }
                let glide = if region == 0 { self.glide } else { None };
                if glide.map_or(false, |g| (g - self.scroll[region]).abs() < 1.0) { self.glide = None; }
                let inside = glide.unwrap_or(self.scroll[region]).clamp(0.0, max);
                moving |= ease(&mut self.scroll[region], inside, dt, 14.0, 0.5);
            }
        }
        moving
    }

    // ---- touches

    /// The slider under a point, if it can be moved.
    fn slider_at(&self, x: f32, y: f32) -> Option<usize> {
        if self.popup || self.detail != 0 || y < self.top() || y > self.bottom() { return None; }
        let region = self.region(x);
        if !self.has_controls(region) { return None; }
        let (cx, cy) = (x - self.left(region), y - self.top() + self.scroll[region]);
        let count = if self.volumes { 6 } else { 2 };
        (0..count).find(|&i| self.track(i).has(cx, cy) && !(i == 4 && self.ring_muted))
    }

    fn hit(&self, x: f32, y: f32) -> i32 {
        if x < 0.0 || x > self.width() || y > self.height() { return if self.popup { NONE } else { CLOSE }; }
        if let Some((i, q)) = self.row_at(x, y) {
            let w = &self.rows[self.list()][i];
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
        if y >= self.bottom() {
            if self.done_btn().has(x, y) { return if self.detail != 0 { DETAIL_DONE } else { DONE }; }
            if self.detail != 0 { return if self.more_btn().has(x, y) { DETAIL_MORE } else { NONE }; }
            if self.settings_btn().has(x, y) { return SETTINGS; }
            if self.edit_btn().has(x, y) { return EDIT; }
            if self.power_btn().has(x, y) { return POWER; }
            return NONE;
        }
        if y < self.top() {
            return if self.detail == 0 && self.output_btn().has(x, y) { OPEN_BLUETOOTH } else { NONE };
        }
        let region = self.region(x);
        let (cx, cy) = (x - self.left(region), y - self.top() + self.scroll[region]);
        if region == 2 { return if TOGGLE.has(cx, cy) { DETAIL_TOGGLE } else { NONE }; }
        if self.has_controls(region) {
            if self.arrow().has(cx, cy) { return VOLUMES; }
            for i in 0..20 {
                let q = self.tile(i);
                if (i < WIDE || (i - WIDE) / 8 == self.page) && q.has(cx, cy) {
                    // Wi-Fi and Bluetooth: the icon toggles, the name opens the list
                    if i < 2 && cx > q.x + 62.0 { return if i == 0 { OPEN_WIFI } else { OPEN_BLUETOOTH }; }
                    return TILE + i as i32;
                }
            }
        }
        if region == 0 {
            let top = self.media_top(self.volumes_t);
            if self.has_media && cx >= 16.0 && cx <= 374.0 && cy >= top && cy <= top + MEDIA_H {
                if cy > top + 50.0 {
                    if cx >= 314.0 { return PLAY; }
                    if cx >= 268.0 { return NEXT; }
                    if cx >= 222.0 { return PREV; }
                }
                return NONE;
            }
            let head = self.rows_top() - NOTES_HEAD;
            if self.view != CONTROLS && !self.rows[0].is_empty() && r(374.0 - CLEAR_W, head, CLEAR_W, NOTES_HEAD - 4.0).has(cx, cy) { return CLEAR; }
        }
        NONE
    }

    fn slide(&mut self, i: usize, x: f32) -> i32 {
        let region = if self.wide { 1 } else { 0 };
        let t = self.track(i);
        self.levels[i] = ((x - self.left(region) - t.x) / t.w).clamp(0.0, 1.0);
        SLIDER + i as i32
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
                self.slider = None;
                self.pull = 0.0;
                self.pull_speed = 0.0;
                self.swipe_speed = 0.0;
                self.drag = Drag::Undecided;
                // a touch stops a moving list instead of opening something
                let flying = self.velocity.abs() > 60.0;
                self.velocity = 0.0;
                self.glide = None;
                if flying { self.long_fired = true; return NONE; }
                // a slider waits to see which way the finger goes, so scrolling past does not change it
                self.slider = self.slider_at(x, y);
                if self.slider.is_none() {
                    let h = self.hit(x, y);
                    self.pressed = (h != NONE).then_some(h);
                }
                NONE
            }
            MOVE => {
                let (dx, dy) = (x - self.start.0, y - self.start.1);
                if self.drag == Drag::Undecided && dx.abs().max(dy.abs()) > 9.0 {
                    self.pressed = None;
                    let region = self.region(self.start.0);
                    let inside = self.start.1 >= self.top() && self.start.1 <= self.bottom();
                    self.drag = if self.popup {
                        match self.rows[0].first() {
                            Some(w) if dx.abs() > dy.abs() => Drag::Row(w.id),
                            _ => Drag::Close,
                        }
                    } else if dx.abs() > dy.abs() {
                        let cy = self.start.1 - self.top() + self.scroll[region];
                        let paging = inside && self.has_controls(region) && self.detail == 0
                            && cy >= self.tile(WIDE).y - 4.0 && cy < self.tile(WIDE).y + 2.0 * self.pitch();
                        match (self.slider, self.row_at(self.start.0, self.start.1)) {
                            (Some(i), _) => Drag::Slide(i),
                            (None, Some((i, _))) if self.detail == 0 => Drag::Row(self.rows[0][i].id),
                            _ if paging => Drag::Page,
                            _ => Drag::Close,
                        }
                    } else if dy > 0.0 && self.scroll[region] <= 0.5 && !self.full && !self.wide && self.detail == 0 {
                        // already at the top, so pulling further stretches the sheet
                        Drag::Expand
                    } else if inside && ((dy < 0.0 && self.scroll[region] < self.max_scroll(region) - 0.5) || (dy > 0.0 && self.scroll[region] > 0.0)) {
                        self.flying = region;
                        Drag::Scroll(region)
                    } else {
                        Drag::Close
                    };
                }
                let out = match self.drag {
                    Drag::Slide(i) => self.slide(i, x),
                    Drag::Expand => {
                        let base = self.target_height();
                        self.height = (base + (y - self.start.1).max(0.0) * 1.6).min(self.full_height.max(base));
                        NONE
                    }
                    Drag::Scroll(region) => {
                        let step = self.last.1 - y;
                        let max = self.max_scroll(region);
                        let past = self.scroll[region] < 0.0 || self.scroll[region] > max;
                        self.scroll[region] += step * if past { 0.4 } else { 1.0 };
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
                    Drag::Close | Drag::Undecided => NONE,
                };
                self.last = (x, y);
                self.last_ms = ms;
                out
            }
            UP => {
                let drag = std::mem::replace(&mut self.drag, Drag::Undecided);
                let pressed = self.pressed.take();
                let slider = self.slider.take();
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
                    Drag::Scroll(_) => {
                        if ms - self.last_ms > 100 { self.velocity = 0.0; }
                        NONE
                    }
                    // a popup is flicked up to hide it, pulled down to open it out
                    Drag::Close if self.popup && dy < -20.0 => CLOSE,
                    Drag::Close if self.popup && dy > 24.0 => match self.rows[0].first_mut() {
                        Some(w) if w.expandable() && !w.open => { w.open = true; EXPANDED }
                        _ => NONE,
                    },
                    // flicked up, or carried far enough and not on its way back down
                    Drag::Close if !self.popup && pull > 20.0 && dy.abs() > dx.abs()
                        && (speed < -450.0 || (pull > (self.height() * 0.25).min(180.0) && speed < 150.0)) => CLOSE,
                    Drag::Undecided if !self.long_fired => match slider {
                        Some(i) => self.slide(i, x),
                        None => pressed.map_or(NONE, |p| self.release(p, x, y)),
                    },
                    _ => NONE,
                }
            }
            _ => { self.drag = Drag::Undecided; self.pressed = None; self.slider = None; self.pull = 0.0; NONE }
        }
    }

    /// A completed tap on `hit`.
    fn release(&mut self, hit: i32, x: f32, y: f32) -> i32 {
        // ripple on whatever was touched
        let area = if let Some((_, q)) = self.row_at(x, y) {
            Some((q, 22.0))
        } else if (TILE..TILE + 20).contains(&hit) || hit == OPEN_WIFI || (hit == OPEN_BLUETOOTH && y >= self.top()) {
            let region = self.region(x);
            let i = if hit == OPEN_WIFI { 0 } else if hit == OPEN_BLUETOOTH { 1 } else { (hit - TILE) as usize };
            let mut q = self.tile(i).down(self.top() - self.scroll[region]);
            q.x += self.left(region);
            Some((q, 24.0))
        } else {
            None
        };
        if let Some((q, radius)) = area { if hit != EXPANDED { self.ripple = Some((q, x, y, 0.0, radius)); } }
        if hit == EXPANDED {
            if let Some((i, _)) = self.row_at(x, y) {
                let l = self.list();
                self.rows[l][i].open = !self.rows[l][i].open;
                if self.rows[l][i].open && !self.popup {
                    // bring the whole card into view, without pushing its top out
                    let top = self.rows_top() + self.rows[l][..i].iter().map(|w| w.h + GAP).sum::<f32>();
                    let end = top + self.rows[l][i].full_height() + GAP;
                    let room = if self.full || self.wide { self.full_height } else { self.max_height } - self.footer() - self.top();
                    let want = (end - room).min(top - 4.0);
                    if want > self.scroll[0] { self.glide = Some(want); }
                }
            }
            return EXPANDED;
        }
        if hit == VOLUMES {
            self.volumes = !self.volumes;
            return EXPANDED;
        }
        if hit == CLEAR {
            // the rows leave first; Android is told once they are gone
            self.clearing = 0.0;
            self.scroll[0] = 0.0;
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

    // ---- drawing

    fn theme(&self) -> Theme {
        // the blue-grey of Android 17 unless a colour was chosen or taken from the wallpaper
        let a = 0xff00_0000 | if self.accent != 0 { self.accent & 0x00ff_ffff } else if self.dark { 0xb6c8ec } else { 0x4b6391 };
        let ink = 0xff17_1c28;
        let on = if luminance(a) > 0.36 { ink } else { 0xffff_ffff };
        let pale = luminance(a) > 0.8;
        let see = if self.blurred { 0xd900_0000 } else { 0xf700_0000 };
        let tint = |base: u32, t: f32| mix(0xff00_0000 | base, a, if pale { 0.0 } else { t }) & 0x00ff_ffff;
        let (back, text, off, track, card) = if self.dark {
            (see | tint(0x131824, 0.07), 0xffee_f1f8, 0xff00_0000 | tint(0x252c3b, 0.08), 0xff00_0000 | tint(0x070a11, 0.04),
                0xff00_0000 | tint(0x222938, 0.08))
        } else {
            (see | tint(0xbfc5d2, 0.14), ink, 0xff00_0000 | tint(0xe6e9f1, 0.08), 0xff00_0000 | tint(0xeef0f7, 0.07),
                0xff00_0000 | tint(0xf1f3f9, 0.05))
        };
        let chip = if pale { 0xffe4_e6ee } else { mix(a, 0xffff_ffff, 0.72) };
        // for thin things drawn straight on a card
        let mark = if pale && !self.dark { ink } else { a };
        let accent = if pale && !self.dark { 0xff3a_4256 } else { a };
        let on = if pale && !self.dark { 0xffff_ffff } else { on };
        Theme { back, text, dim: alpha(text, 0.72), off, track, card, accent, on, chip, chip_fg: ink, mark }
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
        let mut o = Out { v: Vec::with_capacity(1600), dx: 0.0, dy: 0.0, alpha: 1.0 };
        let (w, h) = (self.width(), self.height());
        if self.popup {
            self.draw_popup(&mut o, &t);
            return o.v;
        }
        // corners square off as the sheet reaches the bottom of the screen
        let radius = if self.full || self.wide { (self.full_height - h).clamp(0.0, 32.0) } else { 32.0 };
        o.rect(r(0.0, 0.0, w, h), [0.0, 0.0, radius, radius], t.back);
        o.clip(r(0.0, 0.0, w, h), 0.0);

        self.enter(&mut o, 0);
        self.draw_header(&mut o, &t);

        let (top, bottom) = (self.top(), self.bottom());
        o.clip(r(0.0, top, w, bottom - top), 0.0);
        let d = self.detail_t;
        if d < 0.996 { self.draw_main(&mut o, &t, 1.0 - d, -70.0 * d); }
        if d > 0.004 { self.draw_detail(&mut o, &t, d, 70.0 * (1.0 - d)); }
        o.restore();

        self.enter(&mut o, 4);
        o.dy = 0.0;
        self.draw_footer(&mut o, &t);

        o.alpha = 1.0; o.dx = 0.0; o.dy = 0.0;
        if let Some((q, x, y, age, radius)) = self.ripple {
            let k = age / 0.45;
            let size = 20.0 + out_cubic(k) * q.w.max(q.h) * 1.4;
            o.clip(r(0.0, top, w, bottom - top), 0.0);
            o.clip(q, radius);
            o.round(r(x - size / 2.0, y - size / 2.0, size, size), size / 2.0, alpha(t.text, 0.16 * (1.0 - k)));
            o.restore();
            o.restore();
        }
        o.round(r(w / 2.0 - 36.0, h - 11.0, 72.0, 4.0), 2.0, alpha(t.text, 0.55));
        o.restore();
        o.v
    }

    /// The newest notification alone: a short sheet from the top edge, or a card floating under it.
    fn draw_popup(&self, o: &mut Out, t: &Theme) {
        let h = self.height();
        if self.attached {
            o.rect(r(0.0, 0.0, self.width(), h), [0.0, 0.0, 32.0, 32.0], t.back | 0xff00_0000);
            o.round(r(self.width() / 2.0 - 36.0, h - 11.0, 72.0, 4.0), 2.0, alpha(t.text, 0.55));
        }
        let Some(w) = self.rows[0].first() else { return };
        let q = r((self.width() - 358.0) / 2.0 + w.x, self.top(), 358.0, w.h);
        o.alpha = 1.0 - (w.x.abs() / 420.0).min(1.0) * 0.7;
        if !self.attached {
            // a soft shadow lifts it off whatever is behind
            for k in 1..4 {
                let g = k as f32 * 2.0;
                o.round(r(q.x - g, q.y - g + 3.0, q.w + 2.0 * g, q.h + 2.0 * g), 22.0 + g, 0x1400_0000);
            }
        }
        self.draw_row(o, t, 0, 0, w, q);
        if let Some((q, x, y, age, radius)) = self.ripple {
            let k = age / 0.45;
            let size = 20.0 + out_cubic(k) * q.w.max(q.h) * 1.4;
            o.clip(q, radius);
            o.round(r(x - size / 2.0, y - size / 2.0, size, size), size / 2.0, alpha(t.text, 0.16 * (1.0 - k)));
            o.restore();
        }
    }

    fn draw_header(&self, o: &mut Out, t: &Theme) {
        let b = self.output_btn();
        let right = b.x - 14.0;
        if self.wide {
            o.text(PANEL_TEXT, 22.0, 32.0, 22.0, t.text, true, 90.0, 0, 1);
            o.text(PANEL_TEXT + 1, 108.0, 31.0, 13.0, t.dim, true, 140.0, 0, 1);
            if self.has_media {
                o.text(PANEL_TEXT + 9, 406.0, 31.0, 13.0, t.dim, false, 200.0, 0, 1);
            }
            o.text(PANEL_TEXT + 3, 360.0, 31.0, 12.0, t.dim, false, 140.0, 2, 1);
            o.text(PANEL_TEXT + 2, right, 31.0, 13.0, t.text, true, 60.0, 2, 1);
        } else {
            if self.has_media {
                o.text(PANEL_TEXT + 9, 18.0, 33.0, 12.0, t.dim, false, 200.0, 0, 1);
                o.text(PANEL_TEXT + 10, 18.0, 56.0, 18.0, t.text, true, 200.0, 0, 1);
            } else {
                o.text(PANEL_TEXT, 18.0, 46.0, 30.0, t.text, false, 180.0, 0, 1);
                o.text(PANEL_TEXT + 1, 19.0, 66.0, 12.0, t.dim, true, 180.0, 0, 1);
            }
            o.text(PANEL_TEXT + 2, right, 35.0, 13.0, t.text, true, 70.0, 2, 1);
            o.text(PANEL_TEXT + 3, right, 54.0, 12.0, t.dim, false, 90.0, 2, 1);
        }
        let q = b.inset(self.press[28] * 3.0);
        o.round(q, b.h * 0.3, t.chip);
        o.icon(35, b.x + b.w / 2.0 - 11.0, b.y + b.h / 2.0 - 11.0, 22.0, t.chip_fg, false);
    }

    fn draw_footer(&self, o: &mut Out, t: &Theme) {
        let done = self.done_btn();
        let label = |o: &mut Out, q: R, s: i32, c: u32| o.text(s, q.x + q.w / 2.0, q.y + 26.0, 14.0, c, true, q.w - 16.0, 1, 1);
        // outlined pill: a ring with the sheet's colour inside
        let outlined = |o: &mut Out, q: R| {
            o.round(q, q.h / 2.0, alpha(t.text, 0.7));
            o.round(r(q.x + 1.5, q.y + 1.5, q.w - 3.0, q.h - 3.0), q.h / 2.0 - 1.5, t.back | 0xff00_0000);
        };
        if self.detail != 0 {
            let q = self.more_btn().inset(self.press[20] * 3.0);
            outlined(o, q);
            label(o, q, 23, t.text);
        } else {
            let q = self.settings_btn().inset(self.press[20] * 3.0);
            outlined(o, q);
            label(o, q, 35, t.text);
            for (b, icon, filled, slot) in [(self.edit_btn(), 24, true, 22), (self.power_btn(), 26, false, 23)] {
                o.round(b.inset(self.press[slot] * 3.0), 21.0, t.off);
                o.icon(icon, b.x + 11.0, b.y + 11.0, 20.0, t.text, filled);
            }
        }
        o.round(done.inset(self.press[21] * 3.0), 21.0, t.accent);
        label(o, done, 24, t.on);
    }

    fn draw_slider(&self, o: &mut Out, t: &Theme, i: usize) {
        let q = self.track(i);
        let muted = i == 4 && self.ring_muted;
        let value = if muted { 0.0 } else { self.shown[i] };
        o.text(28 + i as i32, q.x + 2.0, q.y - 6.0, 13.0, t.text, true, 200.0, 0, 1);
        // filled part, a thin bar for a handle, then the rest
        let split = q.x + 4.0 + (q.w - 8.0) * value.clamp(0.0, 1.0);
        let fill = if muted { alpha(t.accent, 0.35) } else { t.accent };
        let left = split - q.x - 6.0;
        if left > 1.0 { o.rect(r(q.x, q.y + 3.0, left, q.h - 6.0), [13.0, 4.0, 4.0, 13.0], fill); }
        let start = (split + 6.0).max(q.x);
        o.rect(r(start, q.y + 3.0, q.x + q.w - start, q.h - 6.0), [4.0, 13.0, 13.0, 4.0], t.track);
        o.round(r(split - 2.0, q.y, 4.0, q.h), 2.0, fill);
        let icon = match i { 0 => 20, 1 => 38, 2 => 37, 3 => if self.ring_muted { 36 } else { 33 }, 4 => 33, _ => 6 };
        let at = q.x + q.w - 32.0;
        let colour = if split > at + 6.0 { t.on } else { t.text };
        o.icon(icon, at, q.y + q.h / 2.0 - 10.0, 20.0, if muted { alpha(t.text, 0.45) } else { colour }, false);
        if muted {
            o.text(34, q.x + 2.0, q.y + q.h + 16.0, 11.0, t.dim, false, 340.0, 0, 1);
        }
    }

    fn draw_controls(&self, o: &mut Out, t: &Theme) {
        self.draw_slider(o, t, 0);
        self.draw_slider(o, t, 1);
        let a = self.arrow();
        o.round(a.inset(self.press[29] * 3.0), 16.0, t.off);
        o.icon(if self.volumes { 32 } else { 31 }, a.x + a.w / 2.0 - 10.0, a.y + a.h / 2.0 - 10.0, 20.0, t.text, false);
        if self.volumes_t > 0.01 {
            let (top, keep) = (self.track(1).y + self.thick() + 4.0, o.alpha);
            o.clip(r(0.0, top, 390.0, self.volumes_t * self.extra()), 0.0);
            o.alpha *= self.volumes_t;
            for i in 2..6 { self.draw_slider(o, t, i); }
            o.alpha = keep;
            o.restore();
        }
        for i in 0..WIDE { self.draw_tile(o, t, i, 0.0); }
        // the small tiles slide sideways between the two pages
        let small = self.tile(WIDE).y;
        o.clip(r(0.0, small - 6.0, 390.0, 2.0 * self.pitch() + 8.0), 0.0);
        for i in WIDE..20 {
            let offset = (((i - WIDE) / 8) as f32 - self.page_pos) * 382.0;
            if offset.abs() < 382.0 { self.draw_tile(o, t, i, offset); }
        }
        o.restore();
        let p = self.page_pos.clamp(0.0, 1.0);
        for k in 0..2 {
            let here = 1.0 - (p - k as f32).abs();
            let width = 7.0 + 9.0 * here;
            let x = if k == 0 { 181.0 } else { 181.0 + 7.0 + 9.0 * (1.0 - p) + 6.0 };
            o.round(r(x, small + 2.0 * self.pitch() + 4.0, width, 7.0), 3.5, mix(alpha(t.text, 0.3), t.text, here));
        }
    }

    fn draw_media(&self, o: &mut Out, t: &Theme, y: f32) {
        o.alpha *= self.media_t;
        let card = r(16.0, y, 358.0, MEDIA_H);
        let (dark, mid) = (mix(t.accent, 0xff00_0000, 0.72), mix(t.accent, 0xff00_0000, 0.35));
        o.gradient(card, 26.0, dark, mid);
        // the cover fills the card, darkened so the words stay readable
        o.image(0, card, 26.0, 1.0);
        o.round(card, 26.0, 0x8c00_0000);
        let white = 0xffff_ffff;
        o.text(PANEL_TEXT + 8, 34.0, y + 24.0, 11.0, 0xccff_ffff, true, 200.0, 0, 1);
        o.text(PANEL_TEXT + 6, 34.0, y + 56.0, 16.0, white, true, 176.0, 0, 1);
        o.text(PANEL_TEXT + 7, 34.0, y + 78.0, 12.0, 0xccff_ffff, false, 176.0, 0, 1);
        o.icon(27, 232.0 - self.press[24] * 3.0, y + 62.0, 20.0, white, true);
        o.icon(28, 278.0 + self.press[25] * 3.0, y + 62.0, 20.0, white, true);
        let play = r(314.0, y + 48.0, 48.0, 48.0).inset(self.press[26] * 3.0);
        o.round(play, 24.0 - 9.0 * self.play_t, mix(t.accent, white, 0.65));
        let icon = if self.play_t > 0.5 { 30 } else { 29 };
        o.icon(icon, play.x + play.w / 2.0 - 11.0, play.y + play.h / 2.0 - 11.0, 22.0, t.chip_fg, true);
        o.round(r(34.0, y + 102.0, 322.0, 3.0), 1.5, 0x55ff_ffff);
        o.round(r(34.0, y + 102.0, 322.0 * self.progress.clamp(0.0, 1.0), 3.0), 1.5, white);
    }

    fn draw_main(&self, o: &mut Out, t: &Theme, fade: f32, shift: f32) {
        let column = |o: &mut Out, region: usize, k: usize| {
            self.enter(o, k);
            o.alpha *= fade;
            o.dx = shift + self.left(region);
            o.dy += self.top() - self.scroll[region];
        };
        if self.view != NOTIFICATIONS {
            column(o, if self.wide { 1 } else { 0 }, 1);
            self.draw_controls(o, t);
        }
        if self.media_t > 0.01 {
            column(o, 0, 2);
            self.draw_media(o, t, self.media_top(self.volumes_t));
        }
        if self.view != CONTROLS {
            column(o, 0, 3);
            let head = self.rows_top() - NOTES_HEAD;
            o.text(25, 20.0, head + 24.0, 13.0, t.text, true, 200.0, 0, 1);
            if !self.rows[0].is_empty() {
                let q = r(374.0 - CLEAR_W, head + 3.0, CLEAR_W, 30.0).inset(self.press[27] * 3.0);
                o.round(q, 15.0, t.off);
                o.text(22, 374.0 - CLEAR_W / 2.0, head + 23.0, 12.0, t.text, true, 80.0, 1, 1);
            } else {
                o.text(26, 195.0, head + NOTES_HEAD + 22.0, 13.0, t.dim, false, 260.0, 1, 1);
            }
            self.draw_rows(o, t, 0, self.rows_top());
        }
    }

    fn draw_detail(&self, o: &mut Out, t: &Theme, fade: f32, shift: f32) {
        o.alpha = fade;
        o.dx = shift + self.left(2);
        o.dy = self.top() - self.scroll[2];
        o.text(PANEL_TEXT + 5, 22.0, 33.0, 22.0, t.text, true, 260.0, 0, 1);
        let k = self.knob;
        o.round(TOGGLE, 17.0, mix(t.off, t.accent, k));
        o.round(r(TOGGLE.x + 4.0 + 26.0 * k, TOGGLE.y + 4.0, 26.0, 26.0), 13.0, mix(t.text, t.on, k));
        self.draw_rows(o, t, 1, DETAIL_HEAD);
    }

    fn draw_tile(&self, o: &mut Out, t: &Theme, i: usize, offset: f32) {
        let mut base = self.tile(i);
        base.x += offset;
        let q = base.inset(self.press[i] * 4.0);
        let a = self.anim[i].clamp(0.0, 1.0);
        let wide = i < WIDE;
        let full = i == 0 || !wide;
        let radius = q.h / 2.0 + (18.0 - q.h / 2.0) * a;
        o.round(q, radius, if full { mix(t.off, t.accent, a) } else { t.off });
        let fg = if full { mix(t.text, t.on, a) } else { t.text };
        if wide {
            let side = q.h - 16.0;
            let chip = r(q.x + 8.0, q.y + 8.0, side, side);
            let chip_on = if i == 0 { t.chip } else { t.accent };
            let icon_on = if i == 0 { t.chip_fg } else { t.on };
            if a > 0.01 { o.round(chip, side / 2.0 - 8.0 * a, alpha(chip_on, a)); }
            let ic = mix(fg, icon_on, a);
            let (ix, iy) = (chip.x + side / 2.0 - 11.0, chip.y + side / 2.0 - 11.0);
            o.icon(i, ix, iy, 22.0, ic, false);
            if i == 0 && self.no_internet { o.icon(22, ix, iy, 22.0, ic, false); }
            let title = if i == 0 && self.has_ssid { PANEL_TEXT + 4 } else { i as i32 };
            let sub = if i == 0 { PANEL_TEXT + 3 } else if (self.mask >> i) & 1 == 1 { 20 } else { 21 };
            let tx = q.x + 62.0;
            let room = q.x + q.w - tx - if i < 2 { 20.0 } else { 8.0 };
            o.text(title, tx, q.y + q.h / 2.0 - 3.0, 13.0, fg, true, room, 0, 1);
            o.text(sub, tx, q.y + q.h / 2.0 + 14.0, 12.0, alpha(fg, 0.8), false, room, 0, 1);
            if i < 2 { o.icon(23, q.x + q.w - 20.0, q.y + q.h / 2.0 - 7.0, 14.0, fg, false); }
        } else {
            o.icon(i, q.x + q.w / 2.0 - 11.0, q.y + q.h / 2.0 - 20.0, 22.0, fg, false);
            o.text(i as i32, q.x + q.w / 2.0, q.y + q.h - 10.0, 10.0, fg, false, q.w - 8.0, 1, 1);
        }
    }

    /// Cards of one list, `first` being where they start within their column.
    fn draw_rows(&self, o: &mut Out, t: &Theme, list: usize, first: f32) {
        let (ay, aa) = (o.dy, o.alpha);
        let ax = o.dx;
        let region = if list == 1 { 2 } else { 0 };
        let (top, bottom) = (self.scroll[region], self.scroll[region] + self.bottom() - self.top());
        let mut y = first;
        for (i, w) in self.rows[list].iter().enumerate() {
            let next = y + w.h + GAP;
            if next > top - 30.0 && y < bottom && w.h > 4.0 {
                let shown = out_cubic(w.appear);
                o.alpha = aa * shown * (1.0 - (w.x.abs() / 420.0).min(1.0) * 0.7);
                o.dx = ax + w.x;
                o.dy = ay + (1.0 - shown) * 26.0;
                self.draw_row(o, t, list, i, w, r(16.0, y, 358.0, w.h));
            }
            y = next;
        }
        o.dx = ax; o.dy = ay; o.alpha = aa;
    }

    fn draw_row(&self, o: &mut Out, t: &Theme, list: usize, i: usize, w: &Row, q: R) {
        let lit = list == 1 && w.flags & F_HIGHLIGHT != 0;
        let press = if list == self.list() && self.pressed == Some(ROW + i as i32) { 2.0 } else { 0.0 };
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
        SETTINGS | DETAIL_MORE => 20,
        DONE | DETAIL_DONE => 21,
        EDIT => 22,
        POWER => 23,
        PREV => 24,
        NEXT => 25,
        PLAY => 26,
        CLEAR => 27,
        VOLUMES => 29,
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
