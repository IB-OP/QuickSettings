//! Quick panel: layout, drawing, hit testing, scrolling and animation. Units are dp on a 390-wide sheet.
//! Text that can be in any language (notifications, device names, song titles) is drawn by Android on top.
use ab_glyph::{Font, FontVec, PxScale, ScaleFont};
use tiny_skia::*;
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
pub const OPEN_WIFI: i32 = 70;
pub const OPEN_BLUETOOTH: i32 = 71;
pub const DETAIL_TOGGLE: i32 = 72;
pub const DETAIL_MORE: i32 = 73;
pub const DETAIL_DONE: i32 = 74;
pub const CLOSE: i32 = 99;
pub const TILE: i32 = 100; // + tile
pub const TILE_LONG: i32 = 200; // + tile
pub const ROW: i32 = 1000; // + row
pub const DISMISS: i32 = 2000; // + row

/// Order must match Controls.java. 0..4 are wide, then two pages of eight.
pub const LABELS: [&str; 20] = [
    "Internet", "Bluetooth", "Do Not Disturb", "Quick Share",
    "Torch", "Cast", "Alarm", "Airplane", "Rotate", "Screenshot", "Hotspot", "Location",
    "Data", "Saver", "Dark", "Sound", "NFC", "Camera", "Lock", "Data saver",
];
const WIDE: usize = 4;
const ICONS: [&str; 20] = [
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
];

#[derive(Clone, Copy)]
pub struct R { pub x: f32, pub y: f32, pub w: f32, pub h: f32 }
impl R {
    fn has(&self, x: f32, y: f32) -> bool { x >= self.x && x <= self.x + self.w && y >= self.y && y <= self.y + self.h }
}

const BRIGHT: R = R { x: 16.0, y: 58.0, w: 358.0, h: 52.0 };
const VOL: R = R { x: 16.0, y: 116.0, w: 358.0, h: 40.0 };
const TILES_Y: f32 = 166.0;
const BUTTONS_Y: f32 = 450.0;
const CLEAR_BTN: R = R { x: 16.0, y: BUTTONS_Y, w: 110.0, h: 42.0 };
const EDIT_BTN: R = R { x: 228.0, y: BUTTONS_Y, w: 42.0, h: 42.0 };
const SETTINGS_BTN: R = R { x: 280.0, y: BUTTONS_Y, w: 42.0, h: 42.0 };
const POWER_BTN: R = R { x: 332.0, y: BUTTONS_Y, w: 42.0, h: 42.0 };
const MEDIA_Y: f32 = 502.0;
const TOGGLE: R = R { x: 310.0, y: 58.0, w: 60.0, h: 34.0 };
const DETAIL_TOP: f32 = 104.0;
const ROW_H: f32 = 58.0;
const ROW_STEP: f32 = 64.0;

/// Position of a tile when its page is showing.
pub fn tile_rect(i: usize) -> R {
    let col = (358.0 - 24.0) / 4.0;
    let (c, row, span) = if i < WIDE { ((i % 2) * 2, i / 2, 2) } else { ((i - WIDE) % 4, 2 + ((i - WIDE) % 8) / 4, 1) };
    R { x: 16.0 + c as f32 * (col + 8.0), y: TILES_Y + row as f32 * 66.0, w: col * span as f32 + 8.0 * (span - 1) as f32, h: 58.0 }
}

fn page_of(i: usize) -> usize { if i < WIDE { 0 } else { (i - WIDE) / 8 } }

struct Theme { scrim: Color, text: Color, off: Color, accent: Color, on: Color, chip: Color, chip_fg: Color, media: [u32; 3], button: Color }

fn mix(a: u32, b: u32, t: f32) -> u32 {
    let ch = |s: u32| (((a >> s) & 255) as f32 * (1.0 - t) + ((b >> s) & 255) as f32 * t).round() as u32;
    ch(16) << 16 | ch(8) << 8 | ch(0)
}

/// Relative luminance, 0 (black) to 1 (white).
fn luminance(c: u32) -> f32 {
    let ch = |s: u32| (((c >> s) & 255) as f32 / 255.0).powf(2.2);
    0.2126 * ch(16) + 0.7152 * ch(8) + 0.0722 * ch(0)
}

fn rgb(c: u32, a: u8) -> Color { Color::from_rgba8((c >> 16) as u8, (c >> 8) as u8, c as u8, a) }

#[derive(Clone, Copy, PartialEq)]
enum Drag { Undecided, Brightness, Volume, Scroll, Page, Row(usize), Close }

pub struct Panel {
    font: FontVec,
    pub mask: u32,
    pub brightness: f32,
    pub volume: f32,
    pub playing: bool,
    pub has_media: bool,
    pub dark: bool,
    pub accent: u32,
    /// time, date, battery, connection status, wifi name, detail title
    pub text: [String; 6],
    /// 0 main view, 1 Wi-Fi list, 2 Bluetooth list
    detail: i32,
    pub detail_on: bool,
    rows: [usize; 2],
    highlight: u64,
    scroll: f32,
    pub max_height: f32,
    pub page: usize,
    anim: [f32; 20],
    pressed: Option<i32>,
    drag: Drag,
    start: (f32, f32),
    last: (f32, f32),
    swipe: f32,
    long_fired: bool,
}

impl Panel {
    pub fn new(font: Vec<u8>) -> Option<Panel> {
        Some(Panel {
            font: FontVec::try_from_vec(font).ok()?,
            mask: 0, brightness: 0.5, volume: 0.5, playing: false, has_media: false, dark: false, accent: 0,
            text: Default::default(), detail: 0, detail_on: false, rows: [0, 0], highlight: 0, scroll: 0.0,
            max_height: 740.0, page: 0, anim: [0.0; 20], pressed: None, drag: Drag::Undecided,
            start: (0.0, 0.0), last: (0.0, 0.0), swipe: 0.0, long_fired: false,
        })
    }

    pub fn set_mask(&mut self, m: u32, snap: bool) {
        self.mask = m;
        if snap {
            for i in 0..20 { self.anim[i] = ((m >> i) & 1) as f32; }
        }
    }

    pub fn detail(&self) -> i32 { self.detail }

    pub fn set_detail(&mut self, kind: i32) {
        if kind != self.detail { self.scroll = 0.0; self.swipe = 0.0; }
        self.detail = kind;
    }

    /// `list` 0 is notifications, 1 is the open Wi-Fi or Bluetooth list. Bit n of `highlight` marks row n.
    pub fn set_rows(&mut self, list: usize, count: usize, highlight: u64) {
        self.rows[list.min(1)] = count.min(60);
        if list == 1 { self.highlight = highlight; }
        self.scroll = self.scroll.clamp(0.0, self.max_scroll());
    }

    fn count(&self) -> usize { self.rows[(self.detail != 0) as usize] }

    fn list_top(&self) -> f32 {
        if self.detail != 0 { DETAIL_TOP } else if self.has_media { MEDIA_Y + 94.0 } else { BUTTONS_Y + 52.0 }
    }

    fn footer(&self) -> f32 { if self.detail != 0 { 74.0 } else { 20.0 } }

    fn content(&self) -> f32 { self.count() as f32 * ROW_STEP }

    /// The sheet never grows past max_height, so part of the screen stays free.
    pub fn height(&self) -> f32 {
        (self.list_top() + self.content() + self.footer()).min(self.max_height)
    }

    fn list_bottom(&self) -> f32 { self.height() - self.footer() }

    fn max_scroll(&self) -> f32 { (self.content() - (self.list_bottom() - self.list_top())).max(0.0) }

    pub fn list_clip(&self) -> (f32, f32) { (self.list_top(), self.list_bottom().max(self.list_top())) }

    /// Visible rows as (row, rectangle), including the sideways offset of a row being swiped.
    pub fn visible_rows(&self) -> Vec<(usize, R)> {
        let (top, bottom) = self.list_clip();
        (0..self.count()).filter_map(|i| {
            let y = top + i as f32 * ROW_STEP - self.scroll;
            let dx = if self.drag == Drag::Row(i) { self.swipe } else { 0.0 };
            (y + ROW_H > top && y < bottom).then_some((i, R { x: 16.0 + dx, y, w: 358.0, h: ROW_H }))
        }).collect()
    }

    fn row_at(&self, x: f32, y: f32) -> Option<usize> {
        let (top, bottom) = self.list_clip();
        if y < top || y > bottom { return None; }
        self.visible_rows().into_iter().find(|(_, r)| r.has(x, y)).map(|(i, _)| i)
    }

    fn done_btn(&self) -> R { R { x: 284.0, y: self.height() - 64.0, w: 90.0, h: 42.0 } }
    fn more_btn(&self) -> R { R { x: 16.0, y: self.height() - 64.0, w: 140.0, h: 42.0 } }

    /// Advances shape and colour transitions; true while something is still moving.
    pub fn tick(&mut self, dt: f32) -> bool {
        let mut moving = false;
        for i in 0..20 {
            let t = ((self.mask >> i) & 1) as f32;
            let d = t - self.anim[i];
            if d.abs() > 0.01 {
                self.anim[i] += d * (dt * 14.0).min(1.0);
                moving = true;
            } else {
                self.anim[i] = t;
            }
        }
        moving
    }

    fn hit(&self, x: f32, y: f32) -> i32 {
        if x < 0.0 || x > 390.0 || y > self.height() { return CLOSE; }
        if let Some(i) = self.row_at(x, y) { return ROW + i as i32; }
        if self.detail != 0 {
            if TOGGLE.has(x, y) { return DETAIL_TOGGLE; }
            if self.more_btn().has(x, y) { return DETAIL_MORE; }
            if self.done_btn().has(x, y) { return DETAIL_DONE; }
            return NONE;
        }
        for i in 0..20 {
            let r = tile_rect(i);
            if (i < WIDE || page_of(i) == self.page) && r.has(x, y) {
                // Wi-Fi and Bluetooth: the icon toggles, the name opens the list
                if i < 2 && x > r.x + 62.0 { return if i == 0 { OPEN_WIFI } else { OPEN_BLUETOOTH }; }
                return TILE + i as i32;
            }
        }
        if self.has_media && y >= MEDIA_Y && y <= MEDIA_Y + 84.0 {
            if x >= 306.0 { return PLAY; }
            if x >= 262.0 { return NEXT; }
            if x >= 218.0 { return PREV; }
        }
        if CLEAR_BTN.has(x, y) && self.rows[0] > 0 { return CLEAR; }
        if EDIT_BTN.has(x, y) { return EDIT; }
        if SETTINGS_BTN.has(x, y) { return SETTINGS; }
        if POWER_BTN.has(x, y) { return POWER; }
        NONE
    }

    fn slide(&mut self, x: f32) -> i32 {
        let v = ((x - BRIGHT.x) / BRIGHT.w).clamp(0.0, 1.0);
        if self.drag == Drag::Volume { self.volume = v; VOLUME } else { self.brightness = v; BRIGHTNESS }
    }

    pub fn touch(&mut self, kind: i32, x: f32, y: f32) -> i32 {
        match kind {
            DOWN => {
                self.start = (x, y);
                self.last = (x, y);
                self.swipe = 0.0;
                self.long_fired = false;
                self.pressed = None;
                self.drag = Drag::Undecided;
                if self.detail == 0 && BRIGHT.has(x, y) { self.drag = Drag::Brightness; return self.slide(x); }
                if self.detail == 0 && VOL.has(x, y) { self.drag = Drag::Volume; return self.slide(x); }
                let h = self.hit(x, y);
                self.pressed = (h != NONE).then_some(h);
                NONE
            }
            MOVE => {
                let (dx, dy) = (x - self.start.0, y - self.start.1);
                if self.drag == Drag::Undecided && dx.abs().max(dy.abs()) > 10.0 {
                    self.pressed = None;
                    let (top, bottom) = self.list_clip();
                    let in_list = self.count() > 0 && y >= top - 10.0 && self.start.1 >= top && self.start.1 <= bottom;
                    self.drag = if dx.abs() > dy.abs() {
                        match self.row_at(self.start.0, self.start.1) {
                            Some(i) if self.detail == 0 => Drag::Row(i),
                            _ if self.detail == 0 && self.start.1 >= TILES_Y + 132.0 && self.start.1 < BUTTONS_Y => Drag::Page,
                            _ => Drag::Close,
                        }
                    } else if in_list && ((dy < 0.0 && self.scroll < self.max_scroll()) || (dy > 0.0 && self.scroll > 0.0)) {
                        Drag::Scroll
                    } else {
                        Drag::Close
                    };
                }
                let out = match self.drag {
                    Drag::Brightness | Drag::Volume => self.slide(x),
                    Drag::Scroll => {
                        self.scroll = (self.scroll - (y - self.last.1)).clamp(0.0, self.max_scroll());
                        NONE
                    }
                    Drag::Row(_) => { self.swipe = dx; NONE }
                    _ => NONE,
                };
                self.last = (x, y);
                out
            }
            UP => {
                let drag = std::mem::replace(&mut self.drag, Drag::Undecided);
                let pressed = self.pressed.take();
                let swipe = std::mem::take(&mut self.swipe);
                let (dx, dy) = (x - self.start.0, y - self.start.1);
                match drag {
                    Drag::Row(i) if swipe.abs() > 100.0 => DISMISS + i as i32,
                    Drag::Page => {
                        if dx < -40.0 { self.page = 1; }
                        if dx > 40.0 { self.page = 0; }
                        NONE
                    }
                    Drag::Close if dy < -60.0 && dy.abs() > dx.abs() => CLOSE,
                    Drag::Undecided if !self.long_fired => pressed.unwrap_or(NONE),
                    _ => NONE,
                }
            }
            _ => { self.drag = Drag::Undecided; self.pressed = None; self.swipe = 0.0; NONE }
        }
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
        let a = if self.accent != 0 { self.accent & 0x00ff_ffff } else if self.dark { 0xcfbdfe } else { 0x5e4b96 };
        let ink = 0x1f1a26;
        let on = if luminance(a) > 0.36 { ink } else { 0xffffff };
        let (scrim, text, off) = if self.dark {
            (rgb(0x16121c, 250), rgb(0xf1ecf7, 255), rgb(0xffffff, 30))
        } else {
            (rgb(0xe4d5e6, 250), rgb(ink, 255), rgb(0xffffff, 170))
        };
        Theme { scrim, text, off, accent: rgb(a, 255), on: rgb(on, 255), chip: rgb(mix(a, 0xffffff, 0.72), 255), chip_fg: rgb(ink, 255),
            media: [mix(a, 0, 0.72), mix(a, 0, 0.45), mix(a, 0, 0.15)], button: rgb(mix(a, 0xffffff, 0.65), 255) }
    }

    /// `pm` is exactly the sheet: 390 x height() dp at `s` pixels per dp.
    pub fn draw(&self, pm: &mut Pixmap, s: f32) {
        let t = self.theme();
        pm.fill(Color::TRANSPARENT);
        let (pw, ph) = (pm.width(), pm.height());
        let mut c = Canvas { pm, s, font: &self.font };
        c.rrect(R { x: 0.0, y: 0.0, w: 390.0, h: self.height() }, [0.0, 0.0, 30.0, 30.0], t.scrim);

        // list rows, clipped to the list area
        let (top, bottom) = self.list_clip();
        if let (Some(mut mask), Some(rect)) = (Mask::new(pw, ph), Rect::from_xywh(0.0, top * s, pw as f32, ((bottom - top) * s).max(1.0))) {
            mask.fill_path(&PathBuilder::from_rect(rect), FillRule::Winding, false, Transform::identity());
            for (i, r) in self.visible_rows() {
                let col = if self.detail != 0 && (self.highlight >> i) & 1 == 1 { t.chip } else { t.off };
                if let Some(p) = round_path(r, [20.0; 4]) {
                    c.pm.fill_path(&p, &paint(col), FillRule::Winding, Transform::from_scale(s, s), Some(&mask));
                }
            }
        }

        c.text(&self.text[0], 22.0, 44.0, 24.0, t.text, false, 140.0);
        let tw = c.width(&self.text[0], 24.0);
        c.text(&self.text[1], 34.0 + tw, 44.0, 13.0, t.text, true, 150.0);
        let w = c.width(&self.text[2], 13.0);
        c.text(&self.text[2], 368.0 - w, 44.0, 13.0, t.text, true, 100.0);

        if self.detail != 0 {
            c.text(&self.text[5], 22.0, 82.0, 20.0, t.text, true, 260.0);
            c.rrect(TOGGLE, [17.0; 4], if self.detail_on { t.accent } else { t.off });
            let knob = R { x: if self.detail_on { TOGGLE.x + 30.0 } else { TOGGLE.x + 4.0 }, y: TOGGLE.y + 4.0, w: 26.0, h: 26.0 };
            c.rrect(knob, [13.0; 4], if self.detail_on { t.on } else { t.text });
            let more = self.more_btn();
            c.rrect(more, [21.0; 4], t.off);
            c.text("More settings", more.x + 24.0, more.y + 26.0, 13.0, t.text, true, 110.0);
            let done = self.done_btn();
            c.rrect(done, [21.0; 4], t.accent);
            c.text("Done", done.x + 29.0, done.y + 26.0, 13.0, t.on, true, 60.0);
        } else {
            self.draw_main(&mut c, &t);
        }
        // grab handle
        c.rrect(R { x: 177.0, y: self.height() - 12.0, w: 36.0, h: 4.0 }, [2.0; 4], t.text);
    }

    fn draw_main(&self, c: &mut Canvas, t: &Theme) {
        // split sliders: brightness and volume
        for (r, value, icon) in [
            (BRIGHT, self.brightness, "M12 8a4 4 0 1 0 0 8a4 4 0 0 0 0-8M12 2v3M12 19v3M2 12h3M19 12h3M5 5l2 2M17 17l2 2M19 5l-2 2M7 17l-2 2"),
            (VOL, self.volume, "M4 9v6h4l5 5V4L8 9zM16 9a4 4 0 0 1 0 6M18.5 6.5a8 8 0 0 1 0 11"),
        ] {
            let split = r.x + (r.w * value).clamp(20.0, r.w - 20.0);
            let (ty, th) = (r.y + 6.0, r.h - 12.0);
            c.rrect(R { x: r.x, y: ty, w: split - r.x - 6.0, h: th }, [12.0, 4.0, 4.0, 12.0], t.accent);
            c.rrect(R { x: split + 6.0, y: ty, w: (r.x + r.w - split - 6.0).max(0.0), h: th }, [4.0, 12.0, 12.0, 4.0], t.off);
            c.rrect(R { x: split - 2.0, y: r.y, w: 4.0, h: r.h }, [2.0; 4], t.accent);
            let col = if split > 340.0 { t.on } else { t.text };
            c.icon(icon, 342.0, r.y + r.h / 2.0 - 10.0, 20.0, col, false);
        }

        for i in 0..20 {
            if i >= WIDE && page_of(i) != self.page { continue; }
            let mut r = tile_rect(i);
            if self.pressed == Some(TILE + i as i32) { r = R { x: r.x + 3.0, y: r.y + 2.0, w: r.w - 6.0, h: r.h - 4.0 }; }
            let a = self.anim[i];
            let on = (self.mask >> i) & 1 == 1;
            let wide = i < WIDE;
            let full = i == 0 || !wide;
            let radius = [(r.h / 2.0) + (18.0 - r.h / 2.0) * a; 4];
            c.rrect(r, radius, t.off);
            if full && a > 0.0 {
                let mut col = t.accent;
                col.set_alpha(a.clamp(0.0, 1.0));
                c.rrect(r, radius, col);
            }
            let fg = if full && on { t.on } else { t.text };
            if wide {
                let chip = R { x: r.x + 10.0, y: r.y + (r.h - 42.0) / 2.0, w: 42.0, h: 42.0 };
                let cr = [21.0 - 8.0 * a; 4];
                let ic = if !on { fg } else if i == 0 { c.rrect(chip, cr, t.chip); t.chip_fg } else { c.rrect(chip, cr, t.accent); t.on };
                c.icon(ICONS[i], chip.x + 10.0, chip.y + 10.0, 22.0, ic, false);
                let status = &self.text[3];
                if i == 0 && (status == "No internet" || status == "Not connected") {
                    c.icon("M4 4l16 16", chip.x + 10.0, chip.y + 10.0, 22.0, ic, false);
                }
                let title = if i == 0 && !self.text[4].is_empty() { &self.text[4] } else { LABELS[i] };
                let sub = if i == 0 && !status.is_empty() { status.as_str() } else if on { "On" } else { "Off" };
                let tx = r.x + 62.0;
                let room = r.x + r.w - tx - if i < 2 { 20.0 } else { 8.0 };
                c.text(title, tx, r.y + r.h / 2.0 - 3.0, 13.0, fg, true, room);
                c.text(sub, tx, r.y + r.h / 2.0 + 14.0, 12.0, fg, false, room);
                if i < 2 { c.icon("M9 6l6 6-6 6", r.x + r.w - 20.0, r.y + r.h / 2.0 - 7.0, 14.0, fg, false); }
            } else {
                c.icon(ICONS[i], r.x + r.w / 2.0 - 11.0, r.y + 9.0, 22.0, fg, false);
                let lw = c.width(LABELS[i], 10.0).min(r.w - 10.0);
                c.text(LABELS[i], r.x + (r.w - lw) / 2.0, r.y + 47.0, 10.0, fg, false, r.w - 10.0);
            }
        }
        // page dots
        for p in 0..2 {
            let w = if p == self.page { 14.0 } else { 7.0 };
            let x = if p == 0 { 184.0 } else if self.page == 0 { 202.0 } else { 195.0 };
            c.rrect(R { x, y: BUTTONS_Y - 14.0, w, h: 7.0 }, [3.5; 4], if p == self.page { t.text } else { t.off });
        }

        if self.rows[0] > 0 {
            c.rrect(CLEAR_BTN, [21.0; 4], t.off);
            c.text("Clear all", 42.0, BUTTONS_Y + 26.0, 13.0, t.text, true, 80.0);
        }
        for (r, d, filled) in [(EDIT_BTN, "M3 17v4h4L18 10l-4-4zM15 5l4 4 2-2-4-4z", true), (SETTINGS_BTN, "M4 7h10M18 7h2M4 17h2M10 17h10M16 5v4M8 15v4", false)] {
            c.rrect(r, [21.0; 4], t.off);
            c.icon(d, r.x + 11.0, r.y + 11.0, 20.0, t.text, filled);
        }
        c.rrect(POWER_BTN, [21.0; 4], t.accent);
        c.icon("M12 3v9M7 6a8 8 0 1 0 10 0", POWER_BTN.x + 11.0, POWER_BTN.y + 11.0, 20.0, t.on, false);

        if self.has_media {
            c.gradient(R { x: 16.0, y: MEDIA_Y, w: 358.0, h: 84.0 }, 24.0, &t.media);
            let white = rgb(0xffffff, 255);
            c.icon("M6 5h2v14H6zM20 5v14L9 12z", 230.0, MEDIA_Y + 32.0, 20.0, white, true);
            c.icon("M16 5h2v14h-2zM4 5l11 7-11 7z", 274.0, MEDIA_Y + 32.0, 20.0, white, true);
            let play = R { x: 310.0, y: MEDIA_Y + 18.0, w: 48.0, h: 48.0 };
            c.rrect(play, [if self.playing { 15.0 } else { 24.0 }; 4], t.button);
            let glyph = if self.playing { "M7 5h4v14H7zM13 5h4v14h-4z" } else { "M8 5l11 7-11 7z" };
            c.icon(glyph, play.x + 13.0, play.y + 13.0, 22.0, t.chip_fg, true);
        }
    }

    /// Colour (0xRRGGBB) Android should use for row text.
    pub fn text_color(&self) -> u32 { if self.dark { 0xf1ecf7 } else { 0x1f1a26 } }

    pub fn row_highlighted(&self, i: usize) -> bool { self.detail != 0 && (self.highlight >> i) & 1 == 1 }
}

struct Canvas<'a> { pm: &'a mut Pixmap, s: f32, font: &'a FontVec }

fn paint(c: Color) -> Paint<'static> {
    let mut p = Paint::default();
    p.set_color(c);
    p.anti_alias = true;
    p
}

fn round_path(r: R, c: [f32; 4]) -> Option<Path> {
    if r.w <= 0.0 || r.h <= 0.0 { return None; }
    let m = r.w.min(r.h) / 2.0;
    let [tl, tr, br, bl] = c.map(|v| v.clamp(0.0, m));
    let k = 0.4477;
    let (x, y, x2, y2) = (r.x, r.y, r.x + r.w, r.y + r.h);
    let mut p = PathBuilder::new();
    p.move_to(x + tl, y);
    p.line_to(x2 - tr, y);
    p.cubic_to(x2 - tr * k, y, x2, y + tr * k, x2, y + tr);
    p.line_to(x2, y2 - br);
    p.cubic_to(x2, y2 - br * k, x2 - br * k, y2, x2 - br, y2);
    p.line_to(x + bl, y2);
    p.cubic_to(x + bl * k, y2, x, y2 - bl * k, x, y2 - bl);
    p.line_to(x, y + tl);
    p.cubic_to(x, y + tl * k, x + tl * k, y, x + tl, y);
    p.close();
    p.finish()
}

fn svg_path(d: &str) -> Option<Path> {
    use svgtypes::{SimplePathSegment as S, SimplifyingPathParser};
    let mut p = PathBuilder::new();
    for seg in SimplifyingPathParser::from(d).flatten() {
        match seg {
            S::MoveTo { x, y } => p.move_to(x as f32, y as f32),
            S::LineTo { x, y } => p.line_to(x as f32, y as f32),
            S::Quadratic { x1, y1, x, y } => p.quad_to(x1 as f32, y1 as f32, x as f32, y as f32),
            S::CurveTo { x1, y1, x2, y2, x, y } => p.cubic_to(x1 as f32, y1 as f32, x2 as f32, y2 as f32, x as f32, y as f32),
            S::ClosePath => p.close(),
        }
    }
    p.finish()
}

impl Canvas<'_> {
    fn rrect(&mut self, r: R, corners: [f32; 4], color: Color) {
        if let Some(p) = round_path(r, corners) {
            self.pm.fill_path(&p, &paint(color), FillRule::Winding, Transform::from_scale(self.s, self.s), None);
        }
    }

    fn gradient(&mut self, r: R, radius: f32, colors: &[u32; 3]) {
        let Some(p) = round_path(r, [radius; 4]) else { return };
        let stops = vec![GradientStop::new(0.0, rgb(colors[0], 255)), GradientStop::new(0.55, rgb(colors[1], 255)), GradientStop::new(1.0, rgb(colors[2], 255))];
        let mut pt = paint(Color::BLACK);
        if let Some(g) = LinearGradient::new(Point::from_xy(r.x, r.y), Point::from_xy(r.x + r.w, r.y + r.h), stops, SpreadMode::Pad, Transform::identity()) {
            pt.shader = g;
        }
        self.pm.fill_path(&p, &pt, FillRule::Winding, Transform::from_scale(self.s, self.s), None);
    }

    fn icon(&mut self, d: &str, x: f32, y: f32, size: f32, color: Color, filled: bool) {
        let Some(p) = svg_path(d) else { return };
        let k = size / 24.0;
        let tf = Transform::from_row(k * self.s, 0.0, 0.0, k * self.s, x * self.s, y * self.s);
        if filled {
            self.pm.fill_path(&p, &paint(color), FillRule::Winding, tf, None);
        } else {
            let st = Stroke { width: 2.0, line_cap: LineCap::Round, line_join: LineJoin::Round, ..Default::default() };
            self.pm.stroke_path(&p, &paint(color), &st, tf, None);
        }
    }

    fn scale(&self, size: f32) -> PxScale {
        // size is the em size, as in CSS
        let em = self.font.units_per_em().unwrap_or(1000.0);
        PxScale::from(size * self.s * self.font.height_unscaled() / em)
    }

    fn width(&self, t: &str, size: f32) -> f32 {
        let f = self.font.as_scaled(self.scale(size));
        t.chars().map(|c| f.h_advance(f.glyph_id(c))).sum::<f32>() / self.s
    }

    /// `y` is the baseline. Text longer than `max` is cut with an ellipsis.
    fn text(&mut self, t: &str, x: f32, y: f32, size: f32, color: Color, bold: bool, max: f32) {
        let mut t = t.to_string();
        if self.width(&t, size) > max {
            while !t.is_empty() && self.width(&t, size) + self.width("…", size) > max { t.pop(); }
            t.push('…');
        }
        let scale = self.scale(size);
        let font = self.font;
        let f = font.as_scaled(scale);
        let c = color.to_color_u8();
        let (w, h) = (self.pm.width() as i32, self.pm.height() as i32);
        let offsets: &[f32] = if bold { &[0.0, 0.3] } else { &[0.0] };
        for off in offsets {
            let mut pen = (x + off) * self.s;
            for ch in t.chars() {
                let id = f.glyph_id(ch);
                let g = id.with_scale_and_position(scale, ab_glyph::point(pen, y * self.s));
                pen += f.h_advance(id);
                let Some(o) = font.outline_glyph(g) else { continue };
                let b = o.px_bounds();
                let data = self.pm.data_mut();
                o.draw(|gx, gy, cov| {
                    let (px, py) = (b.min.x as i32 + gx as i32, b.min.y as i32 + gy as i32);
                    if px < 0 || py < 0 || px >= w || py >= h { return; }
                    let a = cov.clamp(0.0, 1.0) * c.alpha() as f32 / 255.0;
                    let i = ((py * w + px) * 4) as usize;
                    for (k, src) in [c.red(), c.green(), c.blue(), 255].into_iter().enumerate() {
                        data[i + k] = (src as f32 * a + data[i + k] as f32 * (1.0 - a)).round() as u8;
                    }
                });
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    fn panel() -> Panel {
        Panel::new(std::fs::read("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf").unwrap()).unwrap()
    }
    fn tap(p: &mut Panel, x: f32, y: f32) -> i32 {
        p.touch(DOWN, x, y);
        p.touch(UP, x, y)
    }
    fn drag(p: &mut Panel, from: (f32, f32), to: (f32, f32)) -> i32 {
        p.touch(DOWN, from.0, from.1);
        p.touch(MOVE, (from.0 + to.0) / 2.0, (from.1 + to.1) / 2.0);
        p.touch(MOVE, to.0, to.1);
        p.touch(UP, to.0, to.1)
    }
    #[test]
    fn icon_toggles_and_name_opens_the_list() {
        let mut p = panel();
        let (w, b) = (tile_rect(0), tile_rect(1));
        assert_eq!(tap(&mut p, w.x + 20.0, w.y + 20.0), TILE);
        assert_eq!(tap(&mut p, w.x + 100.0, w.y + 20.0), OPEN_WIFI);
        assert_eq!(tap(&mut p, b.x + 20.0, b.y + 20.0), TILE + 1);
        assert_eq!(tap(&mut p, b.x + 100.0, b.y + 20.0), OPEN_BLUETOOTH);
        p.touch(DOWN, w.x + 100.0, w.y + 20.0);
        assert_eq!(p.long_press(), TILE_LONG);
        assert_eq!(p.touch(UP, w.x + 100.0, w.y + 20.0), NONE);
    }
    #[test]
    fn second_page_of_tiles() {
        let mut p = panel();
        let r = tile_rect(4);
        assert_eq!(tap(&mut p, r.x + 5.0, r.y + 5.0), TILE + 4);
        assert_eq!(drag(&mut p, (300.0, 320.0), (100.0, 322.0)), NONE);
        assert_eq!(p.page, 1);
        assert_eq!(tap(&mut p, r.x + 5.0, r.y + 5.0), TILE + 12);
    }
    #[test]
    fn sliders() {
        let mut p = panel();
        assert_eq!(p.touch(DOWN, 374.0, 80.0), BRIGHTNESS);
        assert_eq!(p.brightness, 1.0);
        p.touch(UP, 374.0, 80.0);
        assert_eq!(p.touch(DOWN, 16.0, 135.0), VOLUME);
        assert_eq!(p.volume, 0.0);
    }
    #[test]
    fn notifications_scroll_dismiss_and_never_fill_the_screen() {
        let mut p = panel();
        p.set_rows(0, 20, 0);
        assert_eq!(p.height(), p.max_height);
        let y = p.list_clip().0 + 20.0;
        assert_eq!(tap(&mut p, 100.0, y), ROW);
        assert_eq!(drag(&mut p, (100.0, y), (300.0, y)), DISMISS);
        assert_eq!(drag(&mut p, (100.0, y + 130.0), (100.0, y - 30.0)), NONE);
        assert!(p.visible_rows()[0].0 > 0, "list did not scroll");
        assert_eq!(drag(&mut p, (200.0, 300.0), (200.0, 150.0)), CLOSE);
        let below = p.max_height + 40.0;
        assert_eq!(tap(&mut p, 200.0, below), CLOSE);
    }
    #[test]
    fn detail_view_buttons() {
        let mut p = panel();
        p.set_detail(1);
        p.set_rows(1, 3, 1);
        assert_eq!(tap(&mut p, 340.0, 75.0), DETAIL_TOGGLE);
        let h = p.height();
        assert_eq!(tap(&mut p, 60.0, h - 40.0), DETAIL_MORE);
        assert_eq!(tap(&mut p, 340.0, h - 40.0), DETAIL_DONE);
        assert_eq!(tap(&mut p, 100.0, 120.0), ROW);
    }
}
