use super::Panel;
use jni::objects::{JByteArray, JByteBuffer, JClass, JString};
use jni::sys::{jboolean, jfloat, jfloatArray, jint, jlong};
use jni::JNIEnv;
use tiny_skia::Pixmap;

struct Engine { panel: Panel, pm: Option<Pixmap> }

unsafe fn engine<'a>(h: jlong) -> &'a mut Engine { &mut *(h as *mut Engine) }
unsafe fn panel<'a>(h: jlong) -> &'a mut Panel { &mut engine(h).panel }

#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_create(env: JNIEnv, _c: JClass, font: JByteArray) -> jlong {
    let Ok(bytes) = env.convert_byte_array(font) else { return 0 };
    match Panel::new(bytes) {
        Some(panel) => Box::into_raw(Box::new(Engine { panel, pm: None })) as jlong,
        None => 0,
    }
}

#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_destroy(_e: JNIEnv, _c: JClass, h: jlong) {
    if h != 0 { unsafe { drop(Box::from_raw(h as *mut Engine)) } }
}

#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_state(_e: JNIEnv, _c: JClass, h: jlong, mask: jint, brightness: jfloat, volume: jfloat, playing: jboolean, media: jboolean, dark: jboolean, accent: jint, max_height: jfloat, snap: jboolean) {
    let p = unsafe { panel(h) };
    p.set_mask(mask as u32, snap != 0);
    p.brightness = brightness;
    p.volume = volume;
    p.playing = playing != 0;
    p.has_media = media != 0;
    p.dark = dark != 0;
    p.accent = accent as u32;
    p.max_height = max_height;
}

#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_text(mut env: JNIEnv, _c: JClass, h: jlong, i: jint, s: JString) {
    let Ok(s) = env.get_string(&s) else { return };
    if let Some(slot) = unsafe { panel(h) }.text.get_mut(i as usize) { *slot = s.into(); }
}

#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_detail(_e: JNIEnv, _c: JClass, h: jlong, kind: jint, on: jboolean) {
    let p = unsafe { panel(h) };
    p.set_detail(kind);
    p.detail_on = on != 0;
}

#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_rows(_e: JNIEnv, _c: JClass, h: jlong, list: jint, count: jint, highlight: jlong) {
    unsafe { panel(h) }.set_rows(list as usize, count.max(0) as usize, highlight as u64);
}

#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_touch(_e: JNIEnv, _c: JClass, h: jlong, kind: jint, x: jfloat, y: jfloat) -> jint {
    unsafe { panel(h) }.touch(kind, x, y)
}

#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_longPress(_e: JNIEnv, _c: JClass, h: jlong) -> jint {
    unsafe { panel(h) }.long_press()
}

/// which: 0 brightness, 1 volume, 2 sheet height, 3 open list, 4 row text colour
#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_get(_e: JNIEnv, _c: JClass, h: jlong, which: jint) -> jfloat {
    let p = unsafe { panel(h) };
    match which {
        0 => p.brightness,
        1 => p.volume,
        2 => p.height(),
        3 => p.detail() as f32,
        _ => p.text_color() as f32,
    }
}

/// [clipTop, clipBottom, then row, x, y, highlighted for each visible row]
#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_layout(env: JNIEnv, _c: JClass, h: jlong) -> jfloatArray {
    let p = unsafe { panel(h) };
    let (top, bottom) = p.list_clip();
    let mut out = vec![top, bottom];
    for (i, r) in p.visible_rows() {
        out.extend([i as f32, r.x, r.y, p.row_highlighted(i) as i32 as f32]);
    }
    let Ok(array) = env.new_float_array(out.len() as i32) else { return std::ptr::null_mut() };
    let _ = env.set_float_array_region(&array, 0, &out);
    array.into_raw()
}

/// Draws into a direct RGBA buffer of width*height*4 bytes. Returns true while animating.
#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_render(env: JNIEnv, _c: JClass, h: jlong, buf: JByteBuffer, width: jint, height: jint, dt: jfloat) -> jboolean {
    let e = unsafe { engine(h) };
    let (w, ht) = (width as u32, height as u32);
    let Ok(ptr) = env.get_direct_buffer_address(&buf) else { return 0 };
    let Ok(cap) = env.get_direct_buffer_capacity(&buf) else { return 0 };
    if cap < (w as usize) * (ht as usize) * 4 { return 0; }
    if e.pm.as_ref().map_or(true, |p| p.width() != w || p.height() != ht) { e.pm = Pixmap::new(w, ht); }
    let Some(pm) = e.pm.as_mut() else { return 0 };
    let moving = e.panel.tick(dt);
    e.panel.draw(pm, w as f32 / 390.0);
    unsafe { std::ptr::copy_nonoverlapping(pm.data().as_ptr(), ptr, pm.data().len()) };
    moving as jboolean
}
