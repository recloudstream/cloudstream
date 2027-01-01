//! Uji engine di Linux tanpa layar (EGL surfaceless).
//! Argumen: lebar tinggi input_30fps.rgba output_60fps.rgba
use smoothcore::engine::{Engine, MODE_SMOOTH};
use smoothcore::gl::*;
use std::ffi::c_void;

type P = *mut c_void;
extern "C" {
    fn eglGetPlatformDisplay(platform: u32, native: P, attr: *const isize) -> P;
    fn eglInitialize(d: P, major: *mut i32, minor: *mut i32) -> u32;
    fn eglBindAPI(api: u32) -> u32;
    fn eglChooseConfig(d: P, attr: *const i32, out: *mut P, n: i32, found: *mut i32) -> u32;
    fn eglCreateContext(d: P, c: P, share: P, attr: *const i32) -> P;
    fn eglMakeCurrent(d: P, draw: P, read: P, c: P) -> u32;
}

unsafe fn init_egl() {
    let d = eglGetPlatformDisplay(0x31DD, std::ptr::null_mut(), std::ptr::null());
    assert!(eglInitialize(d, std::ptr::null_mut(), std::ptr::null_mut()) == 1, "eglInitialize");
    eglBindAPI(0x30A0);
    let attr = [0x3033, 0x0001, 0x3040, 0x0040, 0x3038];
    let (mut cfg, mut n) = (std::ptr::null_mut(), 0);
    eglChooseConfig(d, attr.as_ptr(), &mut cfg, 1, &mut n);
    assert!(n == 1, "no config");
    let ctx_attr = [0x3098, 3, 0x30FB, 1, 0x3038];
    let ctx = eglCreateContext(d, cfg, std::ptr::null_mut(), ctx_attr.as_ptr());
    assert!(!ctx.is_null(), "no context");
    assert!(eglMakeCurrent(d, std::ptr::null_mut(), std::ptr::null_mut(), ctx) == 1);
}

fn main() {
    let a: Vec<String> = std::env::args().collect();
    let (w, h): (i32, i32) = (a[1].parse().unwrap(), a[2].parse().unwrap());
    let input = std::fs::read(&a[3]).unwrap();
    let size = (w * h * 4) as usize;
    let mut output = Vec::new();
    unsafe {
        init_egl();
        let mut engine = Engine::new(w, h, false, std::env::var("QUALITY").ok().and_then(|v| v.parse().ok()).unwrap_or(1)).expect("engine");
        let make = || {
            let mut t = 0;
            glGenTextures(1, &mut t);
            glBindTexture(TEXTURE_2D, t);
            glTexStorage2D(TEXTURE_2D, 1, RGBA8, w, h);
            glTexParameteri(TEXTURE_2D, TEXTURE_MIN_FILTER, LINEAR);
            t
        };
        let (src, dst) = (make(), make());
        let mut fbo = 0;
        glGenFramebuffers(1, &mut fbo);
        glBindFramebuffer(FRAMEBUFFER, fbo);
        glFramebufferTexture2D(FRAMEBUFFER, COLOR_ATTACHMENT0, TEXTURE_2D, dst, 0);
        let read = |engine: &Engine, t: f32, out: &mut Vec<u8>| {
            engine.render(fbo, [0, 0, w, h], [1.0, 0.0, 0.0, 1.0, 0.0, 0.0], t, MODE_SMOOTH);
            let start = out.len();
            out.resize(start + size, 0);
            glReadPixels(0, 0, w, h, RGBA, UNSIGNED_BYTE, out[start..].as_mut_ptr().cast());
        };
        for (i, frame) in input.chunks_exact(size).enumerate() {
            glActiveTexture(TEXTURE0);
            glBindTexture(TEXTURE_2D, src);
            glTexSubImage2D(TEXTURE_2D, 0, 0, 0, w, h, RGBA, UNSIGNED_BYTE, frame.as_ptr().cast());
            engine.push_frame(src, [1.0, 0.0, 0.0, 1.0, 0.0, 0.0], true);
            if i > 0 {
                read(&engine, 0.5, &mut output);
            }
            read(&engine, 1.0, &mut output);
        }
        let e = glGetError();
        assert!(e == 0, "GL error 0x{e:x}");
    }
    std::fs::write(&a[4], output).unwrap();
}
