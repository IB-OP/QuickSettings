use super::Panel;
use jni::objects::{JByteArray, JByteBuffer, JClass, JString};
use jni::sys::{jboolean, jfloat, jint, jlong};
use jni::JNIEnv;
use tiny_skia::Pixmap;

struct Engine { panel: Panel, pm: Option<Pixmap> }

unsafe fn engine<'a>(h: jlong) -> &'a mut Engine { &mut *(h as *mut Engine) }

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
pub extern "system" fn Java_com_ibop_quickpanel_Native_state(_e: JNIEnv, _c: JClass, h: jlong, mask: jint, brightness: jfloat, playing: jboolean, dark: jboolean, accent: jint, snap: jboolean) {
    let p = unsafe { &mut engine(h).panel };
    p.set_mask(mask as u32, snap != 0);
    p.brightness = brightness;
    p.playing = playing != 0;
    p.dark = dark != 0;
    p.accent = accent as u32;
}

#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_text(mut env: JNIEnv, _c: JClass, h: jlong, i: jint, s: JString) {
    let Ok(s) = env.get_string(&s) else { return };
    if let Some(slot) = unsafe { engine(h) }.panel.text.get_mut(i as usize) { *slot = s.into(); }
}

#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_touch(_e: JNIEnv, _c: JClass, h: jlong, kind: jint, x: jfloat, y: jfloat) -> jint {
    unsafe { engine(h) }.panel.touch(kind, x, y)
}

#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_longPress(_e: JNIEnv, _c: JClass, h: jlong) -> jint {
    unsafe { engine(h) }.panel.long_press()
}

#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_brightness(_e: JNIEnv, _c: JClass, h: jlong) -> jfloat {
    unsafe { engine(h) }.panel.brightness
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
    let s = w as f32 / 390.0;
    e.panel.draw(pm, s);
    unsafe { std::ptr::copy_nonoverlapping(pm.data().as_ptr(), ptr, pm.data().len()) };
    moving as jboolean
}

/// Height of the sheet in dp; it changes when media starts or stops.
#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_height(_e: JNIEnv, _c: JClass, h: jlong) -> jfloat {
    unsafe { engine(h) }.panel.height()
}
