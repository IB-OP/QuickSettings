use super::{Panel, ICONS, STRINGS};
use jni::objects::{JClass, JFloatArray, JIntArray};
use jni::sys::{jboolean, jfloat, jint, jintArray, jlong, jobjectArray};
use jni::JNIEnv;

unsafe fn panel<'a>(h: jlong) -> &'a mut Panel { &mut *(h as *mut Panel) }

fn ints(env: &mut JNIEnv, data: &[i32]) -> jintArray {
    let Ok(array) = env.new_int_array(data.len() as i32) else { return std::ptr::null_mut() };
    let _ = env.set_int_array_region(&array, 0, data);
    array.into_raw()
}

#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_create(_e: JNIEnv, _c: JClass) -> jlong {
    Box::into_raw(Box::new(Panel::default())) as jlong
}

#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_mode(_e: JNIEnv, _c: JClass, h: jlong, full: jboolean, view: jint, full_height: jfloat, wide: jboolean) {
    let p = unsafe { panel(h) };
    p.wide = wide != 0;
    p.full = full != 0;
    p.view = view;
    p.full_height = full_height;
}

/// Turns the engine into a single notification card; `inset` is the status bar height in dp.
#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_popup(_e: JNIEnv, _c: JClass, h: jlong, attached: jboolean, inset: jfloat, width: jfloat) {
    let p = unsafe { panel(h) };
    p.popup = true;
    p.attached = attached != 0;
    p.inset = inset;
    p.popup_width = width;
}

/// True once the sheet is full screen, however it got there.
#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_isFull(_e: JNIEnv, _c: JClass, h: jlong) -> jboolean {
    unsafe { panel(h) }.full as jboolean
}

#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_destroy(_e: JNIEnv, _c: JClass, h: jlong) {
    if h != 0 { unsafe { drop(Box::from_raw(h as *mut Panel)) } }
}

/// flags: 1 playing, 2 media card, 4 dark theme, 8 no internet, 16 Wi-Fi name known, 32 ring muted, 64 blurred behind
#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_state(env: JNIEnv, _c: JClass, h: jlong, mask: jint, levels: JFloatArray, progress: jfloat, flags: jint, accent: jint, max_height: jfloat, snap: jboolean) {
    let p = unsafe { panel(h) };
    let mut values = p.levels;
    if env.get_float_array_region(&levels, 0, &mut values).is_ok() { p.levels = values; }
    p.progress = progress;
    p.playing = flags & 1 != 0;
    p.has_media = flags & 2 != 0;
    p.dark = flags & 4 != 0;
    p.no_internet = flags & 8 != 0;
    p.has_ssid = flags & 16 != 0;
    p.ring_muted = flags & 32 != 0;
    p.blurred = flags & 64 != 0;
    p.accent = accent as u32;
    p.max_height = max_height;
    p.set_state(mask as u32, snap != 0);
}

#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_backing(_e: JNIEnv, _c: JClass, h: jlong) -> jint {
    unsafe { panel(h) }.backing() as jint
}

#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_opened(_e: JNIEnv, _c: JClass, h: jlong) {
    unsafe { panel(h) }.opened();
}

#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_detail(_e: JNIEnv, _c: JClass, h: jlong, kind: jint, on: jboolean) {
    let p = unsafe { panel(h) };
    p.detail_on = on != 0;
    p.set_detail(kind);
}

#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_rows(env: JNIEnv, _c: JClass, h: jlong, list: jint, ids: JIntArray, flags: JIntArray) {
    let n = env.get_array_length(&ids).unwrap_or(0).min(env.get_array_length(&flags).unwrap_or(0)).max(0) as usize;
    let (mut a, mut b) = (vec![0; n], vec![0; n]);
    if env.get_int_array_region(&ids, 0, &mut a).is_err() || env.get_int_array_region(&flags, 0, &mut b).is_err() { return; }
    unsafe { panel(h) }.set_rows(list.max(0) as usize, &a, &b);
}

#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_touch(_e: JNIEnv, _c: JClass, h: jlong, kind: jint, x: jfloat, y: jfloat, ms: jlong) -> jint {
    unsafe { panel(h) }.touch(kind, x, y, ms)
}

#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_longPress(_e: JNIEnv, _c: JClass, h: jlong) -> jint {
    unsafe { panel(h) }.long_press()
}

#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_event(_e: JNIEnv, _c: JClass, h: jlong) -> jint {
    unsafe { panel(h) }.next_event()
}

/// which: 0..5 slider levels, 6 sheet height, 7 open list, 8 upward pull
#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_get(_e: JNIEnv, _c: JClass, h: jlong, which: jint) -> jfloat {
    let p = unsafe { panel(h) };
    match which {
        0..=5 => p.levels[which as usize],
        6 => p.height(),
        7 => p.detail() as f32,
        _ => p.pull(),
    }
}

/// Advances the animations, then returns [still moving, drawing commands...].
#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_frame(mut env: JNIEnv, _c: JClass, h: jlong, dt: jfloat) -> jintArray {
    let p = unsafe { panel(h) };
    let moving = p.tick(dt);
    let mut out = vec![moving as i32];
    out.extend(p.frame());
    ints(&mut env, &out)
}

#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_icons(mut env: JNIEnv, _c: JClass) -> jintArray {
    debug_assert!(!ICONS.is_empty());
    ints(&mut env, &super::icon_data())
}

#[no_mangle]
pub extern "system" fn Java_com_ibop_quickpanel_Native_strings(mut env: JNIEnv, _c: JClass) -> jobjectArray {
    let Ok(class) = env.find_class("java/lang/String") else { return std::ptr::null_mut() };
    let Ok(array) = env.new_object_array(STRINGS.len() as i32, class, jni::objects::JObject::null()) else { return std::ptr::null_mut() };
    for (i, s) in STRINGS.iter().enumerate() {
        let Ok(js) = env.new_string(s) else { continue };
        let _ = env.set_object_array_element(&array, i as i32, js);
    }
    array.into_raw()
}
