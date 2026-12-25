use panelcore::Panel;
fn main() {
    let font = std::fs::read("/usr/share/fonts/truetype/google-fonts/ofl/roboto/Roboto[wdth,wght].ttf").unwrap();
    for (name, dark) in [("light", false), ("dark", true)] {
        let mut p = Panel::new(font.clone()).unwrap();
        p.dark = dark;
        p.blur = false;
        p.brightness = 0.72;
        p.playing = true;
        p.set_mask(0b1000_0101, true);
        p.text = ["3:30", "Fri, Dec 25", "76%", "Home", "Sample track", "Sample artist"].map(String::from);
        let mut pm = tiny_skia::Pixmap::new(780, 1688).unwrap();
        p.draw(&mut pm, 2.0);
        pm.save_png(format!("{name}.png")).unwrap();
    }
}
