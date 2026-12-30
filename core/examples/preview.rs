//! Paints the engine's drawing commands on a PC, standing in for Android.
use ab_glyph::{Font, FontVec, PxScale, ScaleFont};
use panelcore::*;
use tiny_skia::*;

fn f(v: i32) -> f32 { f32::from_bits(v as u32) }
fn colour(c: i32) -> Color { let c = c as u32; Color::from_rgba8((c >> 16) as u8, (c >> 8) as u8, c as u8, (c >> 24) as u8) }
fn paint(c: i32) -> Paint<'static> { let mut p = Paint::default(); p.set_color(colour(c)); p.anti_alias = true; p }
fn round(x: f32, y: f32, w: f32, h: f32, c: [f32; 4]) -> Option<Path> {
    if w <= 0.0 || h <= 0.0 { return None; }
    let [tl, tr, br, bl] = c.map(|v| v.clamp(0.0, w.min(h) / 2.0));
    let (x2, y2, k) = (x + w, y + h, 0.4477);
    let mut p = PathBuilder::new();
    p.move_to(x + tl, y); p.line_to(x2 - tr, y); p.cubic_to(x2 - tr * k, y, x2, y + tr * k, x2, y + tr);
    p.line_to(x2, y2 - br); p.cubic_to(x2, y2 - br * k, x2 - br * k, y2, x2 - br, y2);
    p.line_to(x + bl, y2); p.cubic_to(x + bl * k, y2, x, y2 - bl * k, x, y2 - bl);
    p.line_to(x, y + tl); p.cubic_to(x, y + tl * k, x + tl * k, y, x + tl, y); p.close(); p.finish()
}
fn icons() -> Vec<Option<Path>> {
    let d = icon_data();
    let mut at = 1;
    (0..d[0]).map(|_| {
        let n = d[at] as usize;
        let seg = &d[at + 1..at + 1 + n];
        at += n + 1;
        let (mut p, mut i) = (PathBuilder::new(), 0);
        while i < seg.len() {
            let v = |k: usize| f(seg[i + k]);
            match seg[i] {
                0 => { p.move_to(v(1), v(2)); i += 3 }
                1 => { p.line_to(v(1), v(2)); i += 3 }
                2 => { p.quad_to(v(1), v(2), v(3), v(4)); i += 5 }
                3 => { p.cubic_to(v(1), v(2), v(3), v(4), v(5), v(6)); i += 7 }
                _ => { p.close(); i += 1 }
            }
        }
        p.finish()
    }).collect()
}
fn sample(src: i32) -> String {
    let fixed = ["9:41", "Sun, Dec 27", "82%", "Wi-Fi", "Home Network", "Wi-Fi", "Blinding Lights", "The Weeknd", "Spotify", "Playing Spotify on", "Phone speaker"];
    if src < 1000 { return STRINGS[src as usize].into(); }
    if src < 2000 { return fixed[(src - 1000) as usize].into(); }
    let k = src - 2000;
    let (list, row, field) = (k / 1000, k % 1000 / 16, k % 1000 % 16);
    if list == 1 { return [["Home Network", "Connected · Strong"], ["PTCL-BB", "Secured · Good"], ["Cafe Guest", "Open · Weak"]][row as usize % 3][(field - 2) as usize].into(); }
    let notes = [
        ["YouTube", "4m", "Code Studio uploaded a video", "I built an Android control center in Rust, and here is how it went", "Play", "Watch later", ""],
        ["WhatsApp", "12m", "Ali", "Are you coming tonight? We are meeting at seven near the park.", "Reply", "Mark read", ""],
        ["Downloads", "1h", "update.apk", "Downloading", "Pause", "Cancel", ""],
    ];
    notes[row as usize % 3][field as usize].into()
}
fn render(p: &Panel, name: &str, font: &FontVec, icons: &[Option<Path>]) {
    let s = 2.0f32;
    let mut pm = Pixmap::new((p.width() * s) as u32, (p.height() * s) as u32).unwrap();
    pm.fill(Color::from_rgba8(60, 80, 110, 255));
    let cmd = p.frame();
    let mut clips: Vec<Mask> = Vec::new();
    let t = Transform::from_scale(s, s);
    let mut i = 0;
    while i < cmd.len() {
        let a = &cmd[i + 1..];
        let v = |k: usize| f(a[k]);
        let mask = clips.last().cloned();
        let m = mask.as_ref();
        match cmd[i] {
            RECT => { if let Some(q) = round(v(0), v(1), v(2), v(3), [v(4), v(5), v(6), v(7)]) { pm.fill_path(&q, &paint(a[8]), FillRule::Winding, t, m); } i += 10 }
            GRADIENT => {
                let mut pt = paint(a[5]);
                if let Some(g) = LinearGradient::new(Point::from_xy(v(0), v(1)), Point::from_xy(v(0) + v(2), v(1) + v(3)),
                    vec![GradientStop::new(0.0, colour(a[5])), GradientStop::new(1.0, colour(a[6]))], SpreadMode::Pad, Transform::identity()) { pt.shader = g; }
                if let Some(q) = round(v(0), v(1), v(2), v(3), [v(4); 4]) { pm.fill_path(&q, &pt, FillRule::Winding, t, m); }
                i += 8
            }
            ICON => {
                let k = v(3) / 24.0;
                let tf = Transform::from_row(k * s, 0.0, 0.0, k * s, v(1) * s, v(2) * s);
                if let Some(q) = &icons[a[0] as usize] {
                    if a[5] != 0 { pm.fill_path(q, &paint(a[4]), FillRule::Winding, tf, m); }
                    else { pm.stroke_path(q, &paint(a[4]), &Stroke { width: 2.0, line_cap: LineCap::Round, line_join: LineJoin::Round, ..Default::default() }, tf, m); }
                }
                i += 7
            }
            TEXT => {
                let (x, y, size, max, align, lines) = (v(1), v(2), v(3), v(6), a[7], a[8]);
                let em = font.units_per_em().unwrap_or(1000.0);
                let scale = PxScale::from(size * s * font.height_unscaled() / em);
                let sf = font.as_scaled(scale);
                let width = |t: &str| t.chars().map(|c| sf.h_advance(sf.glyph_id(c))).sum::<f32>() / s;
                let mut words: Vec<String> = sample(a[0]).split(' ').map(String::from).collect();
                for line in 0..lines {
                    let mut txt = String::new();
                    while !words.is_empty() {
                        let next = if txt.is_empty() { words[0].clone() } else { format!("{txt} {}", words[0]) };
                        if width(&next) > max && !txt.is_empty() { break; }
                        txt = next; words.remove(0);
                    }
                    if (line == lines - 1 && !words.is_empty()) || width(&txt) > max {
                        while width(&format!("{txt}…")) > max && !txt.is_empty() { txt.pop(); }
                        txt.push('…');
                    }
                    let start = match align { 1 => x - width(&txt) / 2.0, 2 => x - width(&txt), _ => x };
                    let col = colour(a[4]).to_color_u8();
                    let (w, h) = (pm.width() as i32, pm.height() as i32);
                    let offsets: &[f32] = if a[5] != 0 { &[0.0, 0.3] } else { &[0.0] };
                    for off in offsets {
                        let mut pen = (start + off) * s;
                        for ch in txt.chars() {
                            let id = sf.glyph_id(ch);
                            let g = id.with_scale_and_position(scale, ab_glyph::point(pen, (y + line as f32 * 18.0) * s));
                            pen += sf.h_advance(id);
                            let Some(o) = font.outline_glyph(g) else { continue };
                            let b = o.px_bounds();
                            let data = pm.data_mut();
                            o.draw(|gx, gy, cov| {
                                let (px, py) = (b.min.x as i32 + gx as i32, b.min.y as i32 + gy as i32);
                                if px < 0 || py < 0 || px >= w || py >= h { return; }
                                if m.map_or(false, |m| m.data()[(py * w + px) as usize] == 0) { return; }
                                let al = cov.clamp(0.0, 1.0) * col.alpha() as f32 / 255.0;
                                let at = ((py * w + px) * 4) as usize;
                                for (k, src) in [col.red(), col.green(), col.blue(), 255].into_iter().enumerate() {
                                    data[at + k] = (src as f32 * al + data[at + k] as f32 * (1.0 - al)).round() as u8;
                                }
                            });
                        }
                    }
                }
                i += 10
            }
            IMAGE => {
                // a stand-in picture
                if let Some(q) = round(v(1), v(2), v(3), v(4), [v(5); 4]) {
                    let mut pt = paint(-1);
                    let c = |r, g, b| Color::from_rgba8(r, g, b, (v(6) * 255.0) as u8);
                    if let Some(g) = LinearGradient::new(Point::from_xy(v(1), v(2)), Point::from_xy(v(1) + v(3), v(2) + v(4)),
                        vec![GradientStop::new(0.0, c(240, 90, 70)), GradientStop::new(1.0, c(80, 60, 200))], SpreadMode::Pad, Transform::identity()) { pt.shader = g; }
                    pm.fill_path(&q, &pt, FillRule::Winding, t, m);
                }
                i += 8
            }
            CLIP => {
                let mut mk = Mask::new(pm.width(), pm.height()).unwrap();
                if let Some(q) = round(v(0), v(1), v(2), v(3).max(0.5), [v(4); 4]) { mk.fill_path(&q, FillRule::Winding, true, t); }
                if let Some(prev) = m { for (a, b) in mk.data_mut().iter_mut().zip(prev.data()) { *a = (*a).min(*b); } }
                clips.push(mk);
                i += 6
            }
            RESTORE => { clips.pop(); i += 1 }
            x => panic!("unknown command {x}"),
        }
    }
    pm.save_png(format!("{name}.png")).unwrap();
}
fn settle(p: &mut Panel) { for _ in 0..600 { if !p.tick(1.0 / 60.0) { return; } } }
fn main() {
    let dir = std::env::args().nth(1).unwrap();
    let font = FontVec::try_from_vec(std::fs::read("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf").unwrap()).unwrap();
    let icons = icons();
    let note = F_DISMISSIBLE | F_LARGE_ICON | 2 << 8 | 2 << 5;
    let make = |dark: bool, wide: bool, height: f32| {
        let mut p = Panel::default();
        p.dark = dark; p.has_media = true; p.playing = true; p.has_ssid = true; p.max_height = height; p.full_height = height;
        p.wide = wide; p.progress = 0.4; p.levels = [0.6, 0.45, 0.25, 0.0, 0.0, 0.3]; p.ring_muted = true;
        p.set_state(0b1_0001_0011, true);
        p.set_rows(0, &[1, 2, 3], &[note | F_PICTURE, note, F_DISMISSIBLE | 1 << 8 | F_PROGRESS | 62 << 17 | 2 << 5]);
        settle(&mut p);
        p
    };
    render(&make(true, false, 800.0), &format!("{dir}/dark"), &font, &icons);
    render(&make(false, false, 800.0), &format!("{dir}/light"), &font, &icons);
    let mut v = make(false, false, 820.0);
    v.volumes = true;
    settle(&mut v);
    render(&v, &format!("{dir}/volumes"), &font, &icons);
    render(&make(true, true, 351.0), &format!("{dir}/wide"), &font, &icons);
    let mut l = make(true, false, 800.0);
    l.detail_on = true;
    l.set_detail(1);
    l.set_rows(1, &[1, 2, 3], &[F_SIMPLE | F_HIGHLIGHT, F_SIMPLE, F_SIMPLE]);
    settle(&mut l);
    render(&l, &format!("{dir}/wifi"), &font, &icons);
    for (name, attached, dark, open) in [("popup-attached", true, true, false), ("popup-floating", false, false, false), ("popup-open", true, false, true)] {
        let mut p = Panel::default();
        p.popup = true; p.attached = attached; p.inset = 30.0; p.dark = dark;
        p.set_rows(0, &[1], &[note | F_PICTURE]);
        settle(&mut p);
        if open {
            let (_, q) = p.visible_rows()[0];
            p.touch(DOWN, 100.0, q.y + 30.0, 0);
            p.touch(MOVE, 100.0, q.y + 90.0, 16);
            p.touch(UP, 100.0, q.y + 90.0, 32);
            settle(&mut p);
        }
        render(&p, &format!("{dir}/{name}"), &font, &icons);
    }
}
