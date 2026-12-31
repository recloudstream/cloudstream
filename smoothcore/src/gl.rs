//! Binding minimal OpenGL ES 3.1 (ditulis manual supaya tidak butuh crate).
#![allow(non_snake_case)]
use std::ffi::{c_char, c_void};

pub const TEXTURE_2D: u32 = 0x0DE1;
pub const TEXTURE_EXTERNAL_OES: u32 = 0x8D65;
pub const TEXTURE0: u32 = 0x84C0;
pub const RGBA8: u32 = 0x8058;
pub const RGBA16F: u32 = 0x881A;
pub const RGBA: u32 = 0x1908;
pub const UNSIGNED_BYTE: u32 = 0x1401;
pub const TEXTURE_MIN_FILTER: u32 = 0x2801;
pub const TEXTURE_MAG_FILTER: u32 = 0x2800;
pub const TEXTURE_WRAP_S: u32 = 0x2802;
pub const TEXTURE_WRAP_T: u32 = 0x2803;
pub const LINEAR: i32 = 0x2601;
pub const CLAMP_TO_EDGE: i32 = 0x812F;
pub const VERTEX_SHADER: u32 = 0x8B31;
pub const FRAGMENT_SHADER: u32 = 0x8B30;
pub const COMPUTE_SHADER: u32 = 0x91B9;
pub const COMPILE_STATUS: u32 = 0x8B81;
pub const LINK_STATUS: u32 = 0x8B82;
pub const FRAMEBUFFER: u32 = 0x8D40;
pub const COLOR_ATTACHMENT0: u32 = 0x8CE0;
pub const WRITE_ONLY: u32 = 0x88B9;
pub const BARRIERS: u32 = 0x0000_0008 | 0x0000_0020; // texture fetch | image access
pub const TRIANGLES: u32 = 0x0004;
pub const COLOR_BUFFER_BIT: u32 = 0x4000;

extern "C" {
    pub fn glCreateShader(kind: u32) -> u32;
    pub fn glShaderSource(s: u32, n: i32, src: *const *const c_char, len: *const i32);
    pub fn glCompileShader(s: u32);
    pub fn glGetShaderiv(s: u32, p: u32, out: *mut i32);
    pub fn glGetShaderInfoLog(s: u32, max: i32, len: *mut i32, log: *mut c_char);
    pub fn glDeleteShader(s: u32);
    pub fn glCreateProgram() -> u32;
    pub fn glAttachShader(p: u32, s: u32);
    pub fn glLinkProgram(p: u32);
    pub fn glGetProgramiv(p: u32, n: u32, out: *mut i32);
    pub fn glGetProgramInfoLog(p: u32, max: i32, len: *mut i32, log: *mut c_char);
    pub fn glDeleteProgram(p: u32);
    pub fn glUseProgram(p: u32);
    pub fn glGetUniformLocation(p: u32, name: *const c_char) -> i32;
    pub fn glUniform1i(l: i32, v: i32);
    pub fn glUniform1f(l: i32, v: f32);
    pub fn glUniform2f(l: i32, a: f32, b: f32);
    pub fn glUniform3f(l: i32, a: f32, b: f32, c: f32);
    pub fn glGenTextures(n: i32, t: *mut u32);
    pub fn glDeleteTextures(n: i32, t: *const u32);
    pub fn glBindTexture(target: u32, t: u32);
    pub fn glActiveTexture(unit: u32);
    pub fn glTexStorage2D(target: u32, levels: i32, fmt: u32, w: i32, h: i32);
    pub fn glTexParameteri(target: u32, p: u32, v: i32);
    pub fn glTexSubImage2D(target: u32, level: i32, x: i32, y: i32, w: i32, h: i32, fmt: u32, ty: u32, data: *const c_void);
    pub fn glBindImageTexture(unit: u32, t: u32, level: i32, layered: u8, layer: i32, access: u32, fmt: u32);
    pub fn glDispatchCompute(x: u32, y: u32, z: u32);
    pub fn glMemoryBarrier(bits: u32);
    pub fn glGenFramebuffers(n: i32, f: *mut u32);
    pub fn glDeleteFramebuffers(n: i32, f: *const u32);
    pub fn glBindFramebuffer(target: u32, f: u32);
    pub fn glFramebufferTexture2D(target: u32, att: u32, textarget: u32, t: u32, level: i32);
    pub fn glViewport(x: i32, y: i32, w: i32, h: i32);
    pub fn glDrawArrays(mode: u32, first: i32, count: i32);
    pub fn glClearColor(r: f32, g: f32, b: f32, a: f32);
    pub fn glClear(mask: u32);
    pub fn glReadPixels(x: i32, y: i32, w: i32, h: i32, fmt: u32, ty: u32, out: *mut c_void);
    pub fn glGetError() -> u32;
}
