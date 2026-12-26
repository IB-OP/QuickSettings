use panelcore::Panel;
fn main() {
    let font = std::fs::read("/usr/share/fonts/truetype/google-fonts/ofl/roboto/Roboto[wdth,wght].ttf").unwrap();
    for name in ["main", "page2", "wifi"] {
        let mut p = Panel::new(font.clone()).unwrap();
        p.brightness = 0.72;
        p.volume = 0.4;
        p.has_media = name == "page2";
        p.playing = true;
        p.set_mask(0b0100_0000_1000_0101, true);
        p.text = ["3:30", "Sat, Dec 26", "76%", "Wi-Fi", "Home network", "Wi-Fi"].map(String::from);
        p.set_rows(0, 5, 0);
        if name == "page2" { p.page = 1; }
        if name == "wifi" {
            p.set_detail(1);
            p.detail_on = true;
            p.set_rows(1, 4, 1);
        }
        let mut pm = tiny_skia::Pixmap::new(780, (p.height() * 2.0) as u32).unwrap();
        p.draw(&mut pm, 2.0);
        pm.save_png(format!("{name}.png")).unwrap();
    }
}
