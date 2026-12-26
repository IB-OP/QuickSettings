//! Quick panel: all layout, drawing, hit testing and animation. Units are dp on a 390-wide canvas.
use ab_glyph::{Font, FontVec, PxScale, ScaleFont};
use tiny_skia::*;
#[cfg(target_os = "android")]
mod jni_api;

pub const DOWN: i32 = 0;
pub const MOVE: i32 = 1;
pub const UP: i32 = 2;
pub const CANCEL: i32 = 3;

pub const NONE: i32 = 0;
pub const BRIGHTNESS: i32 = 1;
pub const TILE: i32 = 10; // + index
pub const TILE_LONG: i32 = 30; // + index
pub const PLAY: i32 = 50;
pub const PREV: i32 = 51;
pub const NEXT: i32 = 52;
pub const SETTINGS: i32 = 60;
pub const POWER: i32 = 61;
pub const EDIT: i32 = 62;
pub const NOTIFICATIONS: i32 = 63;
pub const CLOSE: i32 = 99;

/// Order must match Controls.java
pub const LABELS: [&str; 12] = [
    "Internet", "Bluetooth", "Do Not Disturb", "Quick Share", "Torch", "Cast",
    "Alarm", "Airplane", "Auto-rotate", "Screenshot", "Hotspot", "Location",
];
const WIDE: usize = 4;
const ICONS: [&str; 12] = [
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
];

#[derive(Clone, Copy)]
pub struct R { pub x: f32, pub y: f32, pub w: f32, pub h: f32 }
impl R {
    fn has(&self, x: f32, y: f32) -> bool { x >= self.x && x <= self.x + self.w && y >= self.y && y <= self.y + self.h }
}

const BRIGHT: R = R { x: 16.0, y: 58.0, w: 358.0, h: 56.0 };
const NOTIF_BTN: R = R { x: 16.0, y: 392.0, w: 140.0, h: 44.0 };
const EDIT_BTN: R = R { x: 226.0, y: 392.0, w: 44.0, h: 44.0 };
const SETTINGS_BTN: R = R { x: 278.0, y: 392.0, w: 44.0, h: 44.0 };
const POWER_BTN: R = R { x: 330.0, y: 392.0, w: 44.0, h: 44.0 };
const MEDIA: R = R { x: 16.0, y: 448.0, w: 358.0, h: 84.0 };
const PLAY_BTN: R = R { x: 310.0, y: 466.0, w: 48.0, h: 48.0 };
const PREV_BTN: R = R { x: 222.0, y: 468.0, w: 44.0, h: 44.0 };
const NEXT_BTN: R = R { x: 266.0, y: 468.0, w: 44.0, h: 44.0 };

pub fn tile_rect(i: usize) -> R {
    let col = (358.0 - 24.0) / 4.0;
    let (c, row, span) = if i < WIDE { ((i % 2) * 2, i / 2, 2) } else { ((i - WIDE) % 4, 2 + (i - WIDE) / 4, 1) };
    R { x: 16.0 + c as f32 * (col + 8.0), y: 126.0 + row as f32 * 66.0, w: col * span as f32 + 8.0 * (span - 1) as f32, h: 58.0 }
}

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

pub struct Panel {
    font: FontVec,
    pub mask: u32,
    pub brightness: f32,
    pub playing: bool,
    pub dark: bool,
    pub accent: u32,
    /// time, date, status, wifi name, title, artist
    pub text: [String; 6],
    anim: [f32; 12],
    pressed: Option<i32>,
    drag: bool,
    start: (f32, f32),
    moved: bool,
    long_fired: bool,
}

impl Panel {
    pub fn new(font: Vec<u8>) -> Option<Panel> {
        Some(Panel {
            font: FontVec::try_from_vec(font).ok()?,
            mask: 0, brightness: 0.5, playing: false, dark: false, accent: 0,
            text: Default::default(), anim: [0.0; 12], pressed: None, drag: false,
            start: (0.0, 0.0), moved: false, long_fired: false,
        })
    }

    pub fn set_mask(&mut self, m: u32, snap: bool) {
        self.mask = m;
        if snap {
            for i in 0..12 { self.anim[i] = ((m >> i) & 1) as f32; }
        }
    }

    /// Advances shape/colour transitions; true while something is still moving.
    pub fn tick(&mut self, dt: f32) -> bool {
        let mut moving = false;
        for i in 0..12 {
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

    fn has_media(&self) -> bool { self.playing || !self.text[4].is_empty() }

    /// The panel only covers this much of the screen (dp).
    pub fn height(&self) -> f32 { if self.has_media() { 556.0 } else { 460.0 } }

    fn hit(&self, x: f32, y: f32) -> i32 {
        for i in 0..12 { if tile_rect(i).has(x, y) { return TILE + i as i32; } }
        if self.has_media() {
            if PLAY_BTN.has(x, y) { return PLAY; }
            if PREV_BTN.has(x, y) { return PREV; }
            if NEXT_BTN.has(x, y) { return NEXT; }
        }
        if NOTIF_BTN.has(x, y) { return NOTIFICATIONS; }
        if EDIT_BTN.has(x, y) { return EDIT; }
        if SETTINGS_BTN.has(x, y) { return SETTINGS; }
        if POWER_BTN.has(x, y) { return POWER; }
        if x < 0.0 || x > 390.0 || y > self.height() { return CLOSE; }
        NONE
    }

    fn slide(&mut self, x: f32) -> i32 {
        self.brightness = ((x - BRIGHT.x) / BRIGHT.w).clamp(0.0, 1.0);
        BRIGHTNESS
    }

    pub fn touch(&mut self, kind: i32, x: f32, y: f32) -> i32 {
        match kind {
            DOWN => {
                self.start = (x, y);
                self.moved = false;
                self.long_fired = false;
                if BRIGHT.has(x, y) { self.drag = true; return self.slide(x); }
                let h = self.hit(x, y);
                self.pressed = (h != NONE).then_some(h);
                NONE
            }
            MOVE => {
                if self.drag { return self.slide(x); }
                if (x - self.start.0).abs() > 12.0 || (y - self.start.1).abs() > 12.0 {
                    self.moved = true;
                    self.pressed = None;
                }
                NONE
            }
            UP => {
                let was_drag = std::mem::take(&mut self.drag);
                let p = self.pressed.take();
                if was_drag || self.long_fired { return NONE; }
                if self.start.1 - y > 60.0 { return CLOSE; }
                if self.moved { return NONE; }
                p.unwrap_or(NONE)
            }
            _ => { self.drag = false; self.pressed = None; NONE }
        }
    }

    pub fn long_press(&mut self) -> i32 {
        match self.pressed {
            Some(p) if (TILE..TILE + 12).contains(&p) && !self.moved => {
                self.long_fired = true;
                self.pressed = None;
                TILE_LONG + (p - TILE)
            }
            _ => NONE,
        }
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
        let mut c = Canvas { pm, s, font: &self.font };
        c.rrect(R { x: 0.0, y: 0.0, w: 390.0, h: self.height() }, [0.0, 0.0, 30.0, 30.0], t.scrim);

        c.text(&self.text[0], 22.0, 44.0, 24.0, t.text, false, 140.0);
        let tw = c.width(&self.text[0], 24.0);
        c.text(&self.text[1], 34.0 + tw, 44.0, 13.0, t.text, true, 150.0);
        let w = c.width(&self.text[2], 13.0);
        c.text(&self.text[2], 368.0 - w, 44.0, 13.0, t.text, true, 100.0);

        // split brightness slider
        let split = BRIGHT.x + (BRIGHT.w * self.brightness).clamp(20.0, BRIGHT.w - 20.0);
        c.rrect(R { x: BRIGHT.x, y: 66.0, w: split - BRIGHT.x - 6.0, h: 40.0 }, [14.0, 4.0, 4.0, 14.0], t.accent);
        c.rrect(R { x: split + 6.0, y: 66.0, w: (BRIGHT.x + BRIGHT.w - split - 6.0).max(0.0), h: 40.0 }, [4.0, 14.0, 14.0, 4.0], t.off);
        c.rrect(R { x: split - 2.0, y: BRIGHT.y, w: 4.0, h: BRIGHT.h }, [2.0; 4], t.accent);
        let sun = if split > 340.0 { t.on } else { t.text };
        c.icon("M12 8a4 4 0 1 0 0 8a4 4 0 0 0 0-8M12 2v3M12 19v3M2 12h3M19 12h3M5 5l2 2M17 17l2 2M19 5l-2 2M7 17l-2 2", 340.0, 75.0, 22.0, sun, false);

        for i in 0..12 {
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
                let offline = i == 0 && (self.text[3] == "No internet" || self.text[3] == "Not connected");
                c.icon(ICONS[i], chip.x + 10.0, chip.y + 10.0, 22.0, ic, false);
                if offline { c.icon("M4 4l16 16", chip.x + 10.0, chip.y + 10.0, 22.0, ic, false); }
                // the Internet tile reports the real connection, even with Wi-Fi switched off
                let sub = if i == 0 && !self.text[3].is_empty() { &self.text[3] } else if on { "On" } else { "Off" };
                let tx = r.x + 62.0;
                c.text(LABELS[i], tx, r.y + r.h / 2.0 - 3.0, 13.0, fg, true, r.x + r.w - tx - 8.0);
                c.text(sub, tx, r.y + r.h / 2.0 + 14.0, 12.0, fg, false, r.x + r.w - tx - 8.0);
            } else {
                c.icon(ICONS[i], r.x + r.w / 2.0 - 12.0, r.y + r.h / 2.0 - 12.0, 24.0, fg, false);
            }
        }

        c.rrect(NOTIF_BTN, [22.0; 4], t.off);
        c.text("Notifications", 40.0, 419.0, 13.0, t.text, true, 110.0);
        for (r, d, filled) in [(EDIT_BTN, "M3 17v4h4L18 10l-4-4zM15 5l4 4 2-2-4-4z", true), (SETTINGS_BTN, "M4 7h10M18 7h2M4 17h2M10 17h10M16 5v4M8 15v4", false)] {
            c.rrect(r, [22.0; 4], t.off);
            c.icon(d, r.x + 12.0, r.y + 12.0, 20.0, t.text, filled);
        }
        c.rrect(POWER_BTN, [22.0; 4], t.accent);
        c.icon("M12 3v9M7 6a8 8 0 1 0 10 0", POWER_BTN.x + 12.0, POWER_BTN.y + 12.0, 20.0, t.on, false);

        if self.has_media() {
            c.gradient(MEDIA, 24.0, &t.media);
            let white = rgb(0xffffff, 255);
            let title = if self.text[4].is_empty() { "Now playing" } else { &self.text[4] };
            c.text(title, 32.0, 486.0, 15.0, white, true, 180.0);
            c.text(&self.text[5], 32.0, 506.0, 12.0, white, false, 180.0);
            c.icon("M6 5h2v14H6zM20 5v14L9 12z", PREV_BTN.x + 12.0, PREV_BTN.y + 12.0, 20.0, white, true);
            c.icon("M16 5h2v14h-2zM4 5l11 7-11 7z", NEXT_BTN.x + 12.0, NEXT_BTN.y + 12.0, 20.0, white, true);
            c.rrect(PLAY_BTN, [if self.playing { 15.0 } else { 24.0 }; 4], t.button);
            let glyph = if self.playing { "M7 5h4v14H7zM13 5h4v14h-4z" } else { "M8 5l11 7-11 7z" };
            c.icon(glyph, PLAY_BTN.x + 13.0, PLAY_BTN.y + 13.0, 22.0, t.chip_fg, true);
        }
        // grab handle
        c.rrect(R { x: 177.0, y: self.height() - 12.0, w: 36.0, h: 4.0 }, [2.0; 4], t.text);
    }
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
    #[test]
    fn tap_long_press_slide_and_swipe() {
        let mut p = panel();
        for i in 0..12 {
            let r = tile_rect(i);
            assert_eq!(tap(&mut p, r.x + 5.0, r.y + 5.0), TILE + i as i32);
        }
        let r = tile_rect(1);
        p.touch(DOWN, r.x + 5.0, r.y + 5.0);
        assert_eq!(p.long_press(), TILE_LONG + 1);
        assert_eq!(p.touch(UP, r.x + 5.0, r.y + 5.0), NONE);
        assert_eq!(p.touch(DOWN, 374.0, 90.0), BRIGHTNESS);
        assert_eq!(p.brightness, 1.0);
        p.touch(UP, 374.0, 90.0);
        p.touch(DOWN, 200.0, 380.0);
        p.touch(MOVE, 200.0, 280.0);
        assert_eq!(p.touch(UP, 200.0, 280.0), CLOSE);
        assert_eq!(tap(&mut p, 60.0, 410.0), NOTIFICATIONS);
        assert_eq!(tap(&mut p, 350.0, 410.0), POWER);
        assert_eq!(tap(&mut p, 200.0, 600.0), CLOSE);
    }
    #[test]
    fn media_card_only_takes_room_when_something_plays() {
        let mut p = panel();
        assert_eq!(p.height(), 460.0);
        assert_eq!(tap(&mut p, 330.0, 490.0), CLOSE);
        p.playing = true;
        assert_eq!(p.height(), 556.0);
        assert_eq!(tap(&mut p, 330.0, 490.0), PLAY);
    }
}
