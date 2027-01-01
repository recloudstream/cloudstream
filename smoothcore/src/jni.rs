//! Jembatan ke Java: objek com.lagradost.cloudstream3.ui.player.smooth.SmoothNative
#![allow(non_snake_case)]
use crate::clock::{soften, FrameClock};
use crate::engine::Engine;
use std::ffi::c_void;

type Env = *mut c_void;
type Class = *mut c_void;

struct Session {
    engine: Engine,
    clock: FrameClock,
}

#[cfg(target_os = "android")]
fn log_error(msg: &str) {
    extern "C" {
        fn __android_log_write(prio: i32, tag: *const std::ffi::c_char, text: *const std::ffi::c_char) -> i32;
    }
    let text = std::ffi::CString::new(msg).unwrap_or_default();
    unsafe { __android_log_write(6, c"SmoothCore".as_ptr(), text.as_ptr()) };
}

#[cfg(not(target_os = "android"))]
fn log_error(msg: &str) {
    eprintln!("{msg}");
}

#[no_mangle]
pub extern "system" fn Java_com_lagradost_cloudstream3_ui_player_smooth_SmoothNative_create(_e: Env, _c: Class, w: i32, h: i32, quality: i32) -> i64 {
    match unsafe { Engine::new(w, h, true, quality) } {
        Ok(engine) => Box::into_raw(Box::new(Session { engine, clock: FrameClock::default() })) as i64,
        Err(e) => {
            log_error(&e);
            0
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_lagradost_cloudstream3_ui_player_smooth_SmoothNative_destroy(_e: Env, _c: Class, handle: i64) {
    if handle != 0 {
        drop(unsafe { Box::from_raw(handle as *mut Session) });
    }
}

#[no_mangle]
pub extern "system" fn Java_com_lagradost_cloudstream3_ui_player_smooth_SmoothNative_pushFrame(
    _e: Env,
    _c: Class,
    handle: i64,
    texture: i32,
    a: f32,
    b: f32,
    c: f32,
    d: f32,
    tx: f32,
    ty: f32,
    due_ns: i64,
    estimate: u8,
) -> i64 {
    let Some(s) = (unsafe { (handle as *mut Session).as_mut() }) else { return 0 };
    if s.clock.on_frame(due_ns, due_ns) {
        s.engine.reset();
    }
    unsafe { s.engine.push_frame(texture as u32, [a, b, c, d, tx, ty], estimate != 0) };
    s.clock.due_ns()
}

#[no_mangle]
pub extern "system" fn Java_com_lagradost_cloudstream3_ui_player_smooth_SmoothNative_render(
    _e: Env,
    _c: Class,
    handle: i64,
    fbo: i32,
    content_ns: i64,
    x: i32,
    y: i32,
    w: i32,
    h: i32,
    a: f32,
    b: f32,
    c: f32,
    d: f32,
    tx: f32,
    ty: f32,
    mode: i32,
    strength: f32,
) {
    let Some(s) = (unsafe { (handle as *mut Session).as_mut() }) else { return };
    unsafe { s.engine.render(fbo as u32, [x, y, w, h], [a, b, c, d, tx, ty], soften(s.clock.phase(content_ns), strength), mode) };
}
