use super::*;

fn tap(p: &mut Panel, x: f32, y: f32) -> i32 {
    p.touch(DOWN, x, y, 0);
    p.touch(UP, x, y, 30)
}
fn drag(p: &mut Panel, from: (f32, f32), to: (f32, f32)) -> i32 {
    p.touch(DOWN, from.0, from.1, 0);
    p.touch(MOVE, (from.0 + to.0) / 2.0, (from.1 + to.1) / 2.0, 16);
    p.touch(MOVE, to.0, to.1, 32);
    p.touch(UP, to.0, to.1, 48)
}
/// Runs the animations to the end.
fn settle(p: &mut Panel) {
    for _ in 0..600 { if !p.tick(1.0 / 60.0) { return; } }
    panic!("never came to rest");
}
fn with_rows(n: i32, flags: i32) -> Panel {
    let mut p = Panel::default();
    let ids: Vec<i32> = (0..n).collect();
    p.set_rows(0, &ids, &vec![flags; n as usize]);
    settle(&mut p);
    p
}
/// Screen point inside a rectangle given within a column.
fn at(p: &Panel, q: R, dx: f32, dy: f32) -> (f32, f32) { (q.x + dx, q.y + p.top() + dy) }
const NOTE: i32 = F_DISMISSIBLE | 3 << 8 | F_PICTURE | 2 << 5;

#[test]
fn icon_toggles_and_name_opens_the_list() {
    let mut p = Panel::default();
    settle(&mut p);
    let (x, y) = at(&p, p.tile(0), 20.0, 20.0);
    assert_eq!(tap(&mut p, x, y), TILE);
    assert_eq!(tap(&mut p, x + 80.0, y), OPEN_WIFI);
    let (bx, by) = at(&p, p.tile(1), 20.0, 20.0);
    assert_eq!(tap(&mut p, bx, by), TILE + 1);
    assert_eq!(tap(&mut p, bx + 80.0, by), OPEN_BLUETOOTH);
    p.touch(DOWN, x + 80.0, y, 0);
    assert_eq!(p.long_press(), TILE_LONG);
    assert_eq!(p.touch(UP, x + 80.0, y, 600), NONE);
}

#[test]
fn pages_follow_the_finger_and_glide_into_place() {
    let mut p = Panel::default();
    settle(&mut p);
    let (x, y) = at(&p, p.tile(4), 5.0, 5.0);
    assert_eq!(tap(&mut p, x, y), TILE + 4);
    p.touch(DOWN, 300.0, y, 0);
    p.touch(MOVE, 200.0, y, 16);
    assert!(p.page_pos > 0.2 && p.page_pos < 0.4, "{}", p.page_pos);
    p.touch(UP, 200.0, y, 32);
    assert_eq!(p.page, 1);
    p.tick(1.0 / 60.0);
    assert!(p.page_pos < 0.9, "jumped instead of gliding");
    settle(&mut p);
    assert_eq!(tap(&mut p, x, y), TILE + 12);
}

#[test]
fn a_slider_takes_taps_and_sideways_drags() {
    let mut p = Panel::default();
    settle(&mut p);
    let (x, y) = at(&p, p.track(0), 0.0, 20.0);
    assert_eq!(tap(&mut p, x + 358.0, y), SLIDER);
    assert_eq!(p.levels[0], 1.0);
    let (mx, my) = at(&p, p.track(1), 0.0, 20.0);
    assert_eq!(drag(&mut p, (mx + 200.0, my), (mx, my + 3.0)), NONE);
    assert_eq!(p.levels[1], 0.0);
}

#[test]
fn scrolling_past_a_slider_does_not_move_it() {
    let mut p = with_rows(20, NOTE);
    let (x, y) = at(&p, p.track(0), 100.0, 20.0);
    drag(&mut p, (x, y), (x + 2.0, y - 60.0));
    assert_eq!(p.levels[0], 0.5);
    assert!(p.scroll[0] > 20.0);
}

#[test]
fn the_arrow_reveals_the_other_volumes() {
    let mut p = Panel::default();
    settle(&mut p);
    let before = p.tile(0).y;
    let (x, y) = at(&p, p.arrow(), 20.0, 20.0);
    assert_eq!(tap(&mut p, x, y), EXPANDED);
    settle(&mut p);
    assert!(p.tile(0).y > before + 250.0);
    let (x, y) = at(&p, p.track(5), 308.0 / 2.0, 20.0);
    assert_eq!(tap(&mut p, x, y), SLIDER + 5);
}

#[test]
fn a_muted_ring_locks_notification_volume() {
    let mut p = Panel::default();
    p.ring_muted = true;
    p.volumes = true;
    settle(&mut p);
    let (x, y) = at(&p, p.track(4), 100.0, 20.0);
    assert_eq!(tap(&mut p, x, y), NONE);
    assert_eq!(p.levels[4], 0.5);
}

#[test]
fn done_closes_and_settings_opens_from_the_bottom() {
    let mut p = Panel::default();
    settle(&mut p);
    let (d, s) = (p.done_btn(), p.settings_btn());
    assert_eq!(tap(&mut p, d.x + 10.0, d.y + 10.0), DONE);
    assert_eq!(tap(&mut p, s.x + 10.0, s.y + 10.0), SETTINGS);
}

#[test]
fn landscape_columns_scroll_on_their_own() {
    let mut p = with_rows(10, NOTE);
    p.wide = true;
    p.full_height = 351.0;
    p.height = 351.0;
    settle(&mut p);
    // the first toggles are on screen without scrolling
    assert!(p.tile(3).y + p.tile(3).h <= p.bottom() - p.top() + 8.0);
    drag(&mut p, (100.0, 260.0), (102.0, 120.0));
    assert!(p.scroll[1] > 40.0);
    assert_eq!(p.scroll[0], 0.0);
    drag(&mut p, (600.0, 260.0), (602.0, 120.0));
    assert!(p.scroll[0] > 40.0);
    assert!(p.visible_rows().iter().all(|(_, q)| q.x >= 390.0));
}

#[test]
fn a_flick_keeps_scrolling_and_comes_to_rest_inside() {
    let mut p = with_rows(20, NOTE);
    assert_eq!(p.height(), p.max_height);
    drag(&mut p, (100.0, 500.0), (100.0, 360.0));
    let at_release = p.scroll[0];
    settle(&mut p);
    assert!(p.scroll[0] > at_release + 50.0, "no momentum: {} then {}", at_release, p.scroll[0]);
    assert!(p.scroll[0] <= p.max_scroll(0) + 0.5);
}

#[test]
fn a_swiped_card_leaves_before_android_is_told() {
    let mut p = with_rows(2, NOTE);
    p.scroll[0] = p.max_scroll(0);
    let (_, q) = p.visible_rows()[0];
    drag(&mut p, (q.x + 100.0, q.y + 30.0), (q.x + 260.0, q.y + 32.0));
    assert_eq!(p.next_event(), NONE);
    settle(&mut p);
    assert_eq!(p.next_event(), DISMISS);
}

#[test]
fn flicking_up_closes() {
    let mut p = Panel::default();
    settle(&mut p);
    let h = p.height();
    assert_eq!(drag(&mut p, (200.0, h - 5.0), (200.0, h - 200.0)), CLOSE);
}

#[test]
fn every_frame_is_well_formed() {
    let mut p = with_rows(3, NOTE);
    p.has_media = true;
    p.volumes = true;
    p.ring_muted = true;
    for wide in [false, true] {
        p.wide = wide;
        settle(&mut p);
        let c = p.frame();
        let mut i = 0;
        while i < c.len() {
            i += match c[i] { RECT => 10, GRADIENT => 8, ICON => 7, TEXT => 10, IMAGE => 8, CLIP => 6, RESTORE => 1, x => panic!("{x}") };
        }
        assert_eq!(i, c.len());
    }
}

fn popup(attached: bool) -> Panel {
    let mut p = Panel::default();
    p.popup = true;
    p.attached = attached;
    p.inset = 30.0;
    p.set_rows(0, &[7], &[NOTE]);
    settle(&mut p);
    p
}

#[test]
fn an_attached_popup_covers_the_status_bar_and_the_banner() {
    let p = popup(true);
    assert!(p.height() >= 198.0, "{}", p.height());
    assert!(p.visible_rows()[0].1.y >= 30.0);
    let f = popup(false);
    assert!(f.height() < p.height() - 60.0);
}

#[test]
fn a_popup_opens_hides_and_taps() {
    for attached in [true, false] {
        let mut p = popup(attached);
        let (_, q) = p.visible_rows()[0];
        assert_eq!(tap(&mut p, q.x + 100.0, q.y + 30.0), ROW);
        assert_eq!(drag(&mut p, (q.x + 100.0, q.y + 60.0), (q.x + 102.0, q.y + 10.0)), CLOSE);
        let before = p.height();
        assert_eq!(drag(&mut p, (q.x + 100.0, q.y + 30.0), (q.x + 102.0, q.y + 90.0)), EXPANDED);
        settle(&mut p);
        assert!(p.height() > before + 50.0, "{} then {}", before, p.height());
        let (_, q) = p.visible_rows()[0];
        assert_eq!(tap(&mut p, q.x + 40.0, q.y + q.h - 20.0), ACTION);
    }
}

#[test]
fn a_popup_swiped_sideways_is_dismissed() {
    let mut p = popup(false);
    let (_, q) = p.visible_rows()[0];
    drag(&mut p, (q.x + 100.0, q.y + 30.0), (q.x + 260.0, q.y + 32.0));
    settle(&mut p);
    assert_eq!(p.next_event(), DISMISS);
}

#[test]
fn an_attached_popup_spans_a_phone_on_its_side() {
    let mut p = popup(true);
    p.popup_width = 1000.0;
    settle(&mut p);
    assert_eq!(p.width(), 1000.0);
    assert!(p.height() >= 30.0 + 196.0 - 1.0);
    let (_, q) = p.visible_rows()[0];
    assert_eq!(q.x, 321.0);
    assert_eq!(tap(&mut p, q.x + 100.0, q.y + 30.0), ROW);
}
