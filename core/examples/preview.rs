use panelcore::Panel;
fn main() {
    let font = std::fs::read("/usr/share/fonts/truetype/google-fonts/ofl/roboto/Roboto[wdth,wght].ttf").unwrap();
    for (name, dark, accent) in [("light", false, 0u32), ("red", true, 0xffd60000), ("yellow", false, 0xffffcc00)] {
        let mut p = Panel::new(font.clone()).unwrap();
        p.dark = dark;
        p.accent = accent;
        p.brightness = 0.72;
        p.playing = name == "red";
        p.set_mask(0b1000_0101, true);
        p.text = ["3:30", "Fri, Dec 25", "76%", "No internet", if p.playing { "Sample track" } else { "" }, "Sample artist"].map(String::from);
        let mut pm = tiny_skia::Pixmap::new(780, (p.height() * 2.0) as u32).unwrap();
        p.draw(&mut pm, 2.0);
        pm.save_png(format!("{name}.png")).unwrap();
    }
}
