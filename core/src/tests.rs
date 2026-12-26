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
const NOTE: i32 = F_DISMISSIBLE | 3 << 8 | F_PICTURE | 2 << 5;

#[test]
fn icon_toggles_and_name_opens_the_list() {
    let mut p = Panel::default();
    let (w, b) = (tile_rect(0), tile_rect(1));
    assert_eq!(tap(&mut p, w.x + 20.0, w.y + 20.0), TILE);
    assert_eq!(tap(&mut p, w.x + 100.0, w.y + 20.0), OPEN_WIFI);
    assert_eq!(tap(&mut p, b.x + 20.0, b.y + 20.0), TILE + 1);
    assert_eq!(tap(&mut p, b.x + 100.0, b.y + 20.0), OPEN_BLUETOOTH);
    p.touch(DOWN, w.x + 100.0, w.y + 20.0, 0);
    assert_eq!(p.long_press(), TILE_LONG);
    assert_eq!(p.touch(UP, w.x + 100.0, w.y + 20.0, 600), NONE);
}

#[test]
fn pages_follow_the_finger_and_glide_into_place() {
    let mut p = Panel::default();
    let t = tile_rect(4);
    assert_eq!(tap(&mut p, t.x + 5.0, t.y + 5.0), TILE + 4);
    p.touch(DOWN, 300.0, 340.0, 0);
    p.touch(MOVE, 200.0, 340.0, 16);
    assert!(p.page_pos > 0.2 && p.page_pos < 0.4, "{}", p.page_pos);
    p.touch(UP, 200.0, 340.0, 32);
    assert_eq!(p.page, 1);
    p.tick(1.0 / 60.0);
    assert!(p.page_pos < 0.9, "jumped instead of gliding");
    settle(&mut p);
    assert_eq!(p.page_pos, 1.0);
    assert_eq!(tap(&mut p, t.x + 5.0, t.y + 5.0), TILE + 12);
}

#[test]
fn sliders() {
    let mut p = Panel::default();
    assert_eq!(p.touch(DOWN, 374.0, 100.0, 0), BRIGHTNESS);
    assert_eq!(p.brightness, 1.0);
    p.touch(UP, 374.0, 100.0, 0);
    assert_eq!(p.touch(DOWN, 16.0, 150.0, 0), VOLUME);
    assert_eq!(p.volume, 0.0);
}

#[test]
fn a_flick_keeps_scrolling_and_comes_to_rest_inside() {
    let mut p = with_rows(20, NOTE);
    assert_eq!(p.height(), p.max_height);
    let top = p.list_top();
    drag(&mut p, (100.0, top + 180.0), (100.0, top + 40.0));
    let at_release = p.scroll;
    settle(&mut p);
    assert!(p.scroll > at_release + 50.0, "no momentum: {} then {}", at_release, p.scroll);
    assert!(p.scroll <= p.max_scroll() + 0.5);
}

#[test]
fn swiped_row_flies_off_before_android_is_told() {
    let mut p = with_rows(3, NOTE);
    let y = p.list_top() + 30.0;
    assert_eq!(tap(&mut p, 100.0, y), ROW);
    assert_eq!(drag(&mut p, (100.0, y), (300.0, y)), NONE);
    assert_eq!(p.next_event(), NONE);
    settle(&mut p);
    assert_eq!(p.next_event(), DISMISS);
    assert_eq!(p.next_event(), NONE);
}

#[test]
fn clear_all_waits_for_the_rows_to_leave() {
    let mut p = with_rows(3, NOTE);
    assert_eq!(tap(&mut p, 40.0, BUTTONS_Y + 20.0), NONE);
    settle(&mut p);
    assert_eq!(p.next_event(), CLEAR);
}

#[test]
fn a_card_expands_and_offers_its_buttons() {
    let mut p = with_rows(1, NOTE);
    let top = p.list_top();
    assert_eq!(tap(&mut p, 350.0, top + 20.0), EXPANDED);
    settle(&mut p);
    let (_, q) = p.visible_rows()[0];
    assert!(q.h > 250.0, "{}", q.h);
    assert_eq!(tap(&mut p, 80.0, q.y + q.h - 20.0), ACTION);
    assert_eq!(tap(&mut p, 300.0, q.y + q.h - 20.0), ACTION + 1);
}

#[test]
fn closing_and_the_list_view() {
    let mut p = Panel::default();
    assert_eq!(drag(&mut p, (200.0, 300.0), (200.0, 150.0)), CLOSE);
    p.set_detail(1);
    p.set_rows(1, &[7, 8, 9], &[F_SIMPLE | F_HIGHLIGHT, F_SIMPLE, F_SIMPLE]);
    settle(&mut p);
    assert_eq!(tap(&mut p, 340.0, 100.0), DETAIL_TOGGLE);
    let h = p.height();
    assert_eq!(tap(&mut p, 60.0, h - 40.0), DETAIL_MORE);
    assert_eq!(tap(&mut p, 340.0, h - 40.0), DETAIL_DONE);
    assert_eq!(tap(&mut p, 100.0, DETAIL_TOP + 20.0), ROW);
    assert_eq!(tap(&mut p, 200.0, h + 40.0), CLOSE);
}

#[test]
fn a_popup_can_be_tapped_pulled_open_and_flicked_away() {
    let mut p = Panel { popup: true, ..Panel::default() };
    p.set_rows(0, &[1], &[NOTE]);
    settle(&mut p);
    assert_eq!(p.height(), 92.0 + GAP);
    assert_eq!(tap(&mut p, 100.0, 60.0), ROW);
    assert_eq!(drag(&mut p, (100.0, 40.0), (102.0, 90.0)), EXPANDED);
    settle(&mut p);
    assert!(p.height() > 250.0);
    assert_eq!(drag(&mut p, (100.0, 90.0), (102.0, 40.0)), CLOSE);
    drag(&mut p, (100.0, 40.0), (320.0, 42.0));
    settle(&mut p);
    assert_eq!(p.next_event(), DISMISS);
}

#[test]
fn scrolling_up_moves_the_controls_away_for_notifications() {
    let mut p = with_rows(12, NOTE);
    let t = tile_rect(4);
    drag(&mut p, (100.0, 600.0), (100.0, 100.0));
    settle(&mut p);
    assert!(p.scroll > 400.0, "{}", p.scroll);
    assert!(p.visible_rows().iter().any(|(_, q)| q.y < t.y), "notifications did not reach the top");
    // the tile is no longer where it was
    assert_ne!(tap(&mut p, t.x + 5.0, t.y + 5.0), TILE + 4);
    // the handle still closes the panel
    let h = p.height();
    assert_eq!(drag(&mut p, (195.0, h - 8.0), (195.0, h - 140.0)), CLOSE);
}

#[test]
fn pulling_further_makes_it_full_screen() {
    let mut p = with_rows(1, NOTE);
    p.full_height = 900.0;
    let h = p.height();
    assert!(h < 900.0);
    p.touch(DOWN, 200.0, 250.0, 0);
    p.touch(MOVE, 200.0, 300.0, 16);
    p.touch(MOVE, 200.0, 380.0, 32);
    assert!(p.height() > h + 100.0, "did not follow the finger");
    assert_eq!(p.touch(UP, 200.0, 380.0, 48), EXPANDED_FULL);
    settle(&mut p);
    assert_eq!(p.height(), 900.0);
    // and a swipe up still closes it
    assert_eq!(drag(&mut p, (195.0, 890.0), (195.0, 700.0)), CLOSE);
}

#[test]
fn split_screens_keep_notifications_and_controls_apart() {
    let t = tile_rect(4);
    let mut notes = with_rows(2, NOTE);
    notes.view = NOTIFICATIONS;
    notes.full = true;
    settle(&mut notes);
    assert!(notes.visible_rows()[0].1.y < 100.0);
    assert_eq!(tap(&mut notes, 100.0, 120.0), ROW);
    assert_ne!(tap(&mut notes, t.x + 5.0, t.y + 5.0), TILE + 4);
    assert_eq!(notes.touch(DOWN, 200.0, 100.0, 0), NONE);
    notes.touch(CANCEL, 200.0, 100.0, 0);
    let h = notes.height();
    assert_eq!(tap(&mut notes, 195.0, h - 40.0), NONE);
    settle(&mut notes);
    assert_eq!(notes.next_event(), CLEAR);

    let mut controls = with_rows(2, NOTE);
    controls.view = CONTROLS;
    controls.full = true;
    settle(&mut controls);
    assert!(controls.visible_rows().is_empty());
    assert_eq!(tap(&mut controls, t.x + 5.0, t.y + 5.0), TILE + 4);
}

#[test]
fn the_sheet_follows_an_upward_swipe() {
    let mut p = Panel::default();
    p.touch(DOWN, 200.0, 450.0, 0);
    p.touch(MOVE, 200.0, 350.0, 200);
    assert_eq!(p.pull(), 91.0);
    p.touch(MOVE, 200.0, 250.0, 400);
    assert_eq!(p.pull(), 191.0);
    // held still, then let go: far enough to close
    assert_eq!(p.touch(UP, 200.0, 250.0, 900), CLOSE);
    // a short slow drag springs back
    p.touch(DOWN, 200.0, 450.0, 0);
    p.touch(MOVE, 200.0, 390.0, 300);
    assert_eq!(p.touch(UP, 200.0, 390.0, 800), NONE);
    assert_eq!(p.pull(), 0.0);
    // pulled up and then thrown back down stays open
    p.touch(DOWN, 200.0, 450.0, 0);
    p.touch(MOVE, 200.0, 150.0, 100);
    p.touch(MOVE, 200.0, 250.0, 150);
    assert_eq!(p.touch(UP, 200.0, 250.0, 160), NONE);
}

#[test]
fn a_swipe_stays_with_its_card_when_the_list_changes() {
    let mut p = with_rows(2, NOTE);
    let y = p.list_top() + 30.0;
    p.touch(DOWN, 100.0, y, 0);
    p.touch(MOVE, 160.0, y, 16);
    // a new notification arrives on top, mid-swipe
    p.set_rows(0, &[9, 0, 1], &[NOTE, NOTE, NOTE]);
    p.touch(MOVE, 320.0, y, 32);
    p.touch(UP, 320.0, y, 48);
    settle(&mut p);
    assert_eq!(p.next_event(), DISMISS + 1);
}

#[test]
fn short_flicks_dismiss_but_fixed_cards_do_not() {
    let mut p = with_rows(1, NOTE);
    let y = p.list_top() + 30.0;
    p.touch(DOWN, 100.0, y, 0);
    p.touch(MOVE, 120.0, y, 16);
    p.touch(MOVE, 170.0, y, 32);
    p.touch(UP, 170.0, y, 40);
    settle(&mut p);
    assert_eq!(p.next_event(), DISMISS);
    let mut p = with_rows(1, F_SIMPLE);
    let y = p.list_top() + 30.0;
    drag(&mut p, (100.0, y), (340.0, y));
    settle(&mut p);
    assert_eq!(p.next_event(), NONE);
    assert_eq!(p.visible_rows()[0].1.x, 16.0);
}

#[test]
fn an_attached_popup_is_tall_enough_to_hide_the_system_one() {
    let mut p = Panel::default();
    p.popup = true;
    p.attached = true;
    p.inset = 32.0;
    p.set_rows(0, &[1], &[F_DISMISSIBLE | 1 << 8]);
    settle(&mut p);
    assert_eq!(p.height(), 200.0);
}

#[test]
fn landscape_puts_notifications_beside_the_controls() {
    let mut p = with_rows(8, NOTE);
    p.wide = true;
    p.full_height = 530.0;
    p.has_media = true;
    p.set_state(0, true);
    settle(&mut p);
    assert_eq!((p.width(), p.height()), (780.0, 530.0));
    let first = p.visible_rows()[0].1;
    assert!(first.x > 390.0 && first.y < 200.0);
    // controls on the left still work
    let t = tile_rect(4);
    assert_eq!(tap(&mut p, t.x + 5.0, t.y + 5.0), TILE + 4);
    assert_eq!(tap(&mut p, 390.0 + 340.0, 12.0 + 80.0), PLAY);
    assert_eq!(tap(&mut p, 500.0, first.y + 30.0), ROW);
    // scrolling the right column leaves the left alone
    drag(&mut p, (600.0, 450.0), (600.0, 100.0));
    settle(&mut p);
    assert!(p.scroll > 100.0);
    assert_eq!(tap(&mut p, t.x + 5.0, t.y + 5.0), TILE + 4);
    // swiping up on the left closes
    assert_eq!(drag(&mut p, (200.0, 450.0), (200.0, 150.0)), CLOSE);
}

#[test]
fn a_button_opens_recent_apps() {
    let mut p = Panel::default();
    assert_eq!(tap(&mut p, 196.0, BUTTONS_Y + 20.0), RECENTS);
}
