//! Engine MEMC (Motion Estimation, Motion Compensation) di GPU.
//! Semua fungsi harus dipanggil dari thread yang memegang context OpenGL ES 3.1.
use crate::gl::*;
use std::ffi::{CStr, CString};

const LEVELS: usize = 4;
const BLOCK: i32 = 8;

pub const MODE_ORIGINAL: i32 = 0;
pub const MODE_SMOOTH: i32 = 1;
pub const MODE_COMPARE: i32 = 2;

#[derive(Clone, Copy)]
struct Tex {
    id: u32,
    w: i32,
    h: i32,
}

impl Tex {
    unsafe fn new(w: i32, h: i32, fmt: u32) -> Tex {
        let mut id = 0;
        glGenTextures(1, &mut id);
        glBindTexture(TEXTURE_2D, id);
        glTexStorage2D(TEXTURE_2D, 1, fmt, w, h);
        glTexParameteri(TEXTURE_2D, TEXTURE_MIN_FILTER, LINEAR);
        glTexParameteri(TEXTURE_2D, TEXTURE_MAG_FILTER, LINEAR);
        glTexParameteri(TEXTURE_2D, TEXTURE_WRAP_S, CLAMP_TO_EDGE);
        glTexParameteri(TEXTURE_2D, TEXTURE_WRAP_T, CLAMP_TO_EDGE);
        Tex { id, w, h }
    }
    unsafe fn bind(&self, unit: u32) {
        glActiveTexture(TEXTURE0 + unit);
        glBindTexture(TEXTURE_2D, self.id);
    }
}

struct Frame {
    color: Tex,
    luma: [Tex; LEVELS],
}

pub struct Engine {
    pub width: i32,
    pub height: i32,
    external: bool,
    /// 0 = ringan, 1 = seimbang, 2 = teliti (jangkauan pencarian gerak).
    quality: i32,
    frames: [Frame; 2],
    cur: usize,
    count: u32,
    motion_valid: bool,
    field: [Tex; LEVELS],
    smoothed: Tex,
    scene: Tex,
    fbo: u32,
    copy: u32,
    down: u32,
    motion: u32,
    median: u32,
    scene_prog: u32,
    warp: u32,
}

unsafe fn shader(kind: u32, src: &str) -> Result<u32, String> {
    let s = glCreateShader(kind);
    let c = CString::new(src).unwrap();
    let p = c.as_ptr();
    glShaderSource(s, 1, &p, std::ptr::null());
    glCompileShader(s);
    let mut ok = 0;
    glGetShaderiv(s, COMPILE_STATUS, &mut ok);
    if ok == 0 {
        let mut log = [0 as std::ffi::c_char; 2048];
        glGetShaderInfoLog(s, 2048, std::ptr::null_mut(), log.as_mut_ptr());
        return Err(CStr::from_ptr(log.as_ptr()).to_string_lossy().into_owned());
    }
    Ok(s)
}

unsafe fn program(parts: &[(u32, &str)]) -> Result<u32, String> {
    let p = glCreateProgram();
    for &(kind, src) in parts {
        let s = shader(kind, src)?;
        glAttachShader(p, s);
        glDeleteShader(s);
    }
    glLinkProgram(p);
    let mut ok = 0;
    glGetProgramiv(p, LINK_STATUS, &mut ok);
    if ok == 0 {
        let mut log = [0 as std::ffi::c_char; 2048];
        glGetProgramInfoLog(p, 2048, std::ptr::null_mut(), log.as_mut_ptr());
        return Err(CStr::from_ptr(log.as_ptr()).to_string_lossy().into_owned());
    }
    Ok(p)
}

unsafe fn loc(p: u32, name: &CStr) -> i32 {
    glGetUniformLocation(p, name.as_ptr())
}

unsafe fn dispatch(out: Tex, fmt: u32) {
    glBindImageTexture(0, out.id, 0, 0, 0, WRITE_ONLY, fmt);
    glDispatchCompute(((out.w + 7) / 8) as u32, ((out.h + 7) / 8) as u32, 1);
    glMemoryBarrier(BARRIERS);
}

impl Engine {
    /// `external` = true kalau sumbernya SurfaceTexture Android (samplerExternalOES).
    pub unsafe fn new(width: i32, height: i32, external: bool, quality: i32) -> Result<Engine, String> {
        if width < 64 || height < 64 {
            return Err("video terlalu kecil".into());
        }
        while glGetError() != 0 {} // buang error lama dari luar engine
        let vert = include_str!("../shaders/quad.vert");
        let header = if external {
            "#version 310 es\n#extension GL_OES_EGL_image_external_essl3 : require\n#define EXTERNAL\n"
        } else {
            "#version 310 es\n"
        };
        let copy_src = format!("{header}{}", include_str!("../shaders/copy.frag"));
        let copy = program(&[(VERTEX_SHADER, vert), (FRAGMENT_SHADER, &copy_src)])?;
        let warp = program(&[(VERTEX_SHADER, vert), (FRAGMENT_SHADER, include_str!("../shaders/warp.frag"))])?;
        let down = program(&[(COMPUTE_SHADER, include_str!("../shaders/down.comp"))])?;
        let motion = program(&[(COMPUTE_SHADER, include_str!("../shaders/motion.comp"))])?;
        let median = program(&[(COMPUTE_SHADER, include_str!("../shaders/median.comp"))])?;
        let scene_prog = program(&[(COMPUTE_SHADER, include_str!("../shaders/scene.comp"))])?;

        let luma_size = |l: usize| ((width >> (l + 1)).max(1), (height >> (l + 1)).max(1));
        let frame = || Frame {
            color: Tex::new(width, height, RGBA8),
            luma: std::array::from_fn(|l| {
                let (w, h) = luma_size(l);
                Tex::new(w, h, RGBA8)
            }),
        };
        let grid = |l: usize| {
            let (w, h) = luma_size(l);
            ((w + BLOCK - 1) / BLOCK, (h + BLOCK - 1) / BLOCK)
        };
        let frames = [frame(), frame()];
        let field = std::array::from_fn(|l| {
            let (w, h) = grid(l);
            Tex::new(w, h, RGBA16F)
        });
        let (gw, gh) = grid(0);
        let mut fbo = 0;
        glGenFramebuffers(1, &mut fbo);
        let engine = Engine {
            width,
            height,
            external,
            quality,
            frames,
            cur: 0,
            count: 0,
            motion_valid: false,
            field,
            smoothed: Tex::new(gw, gh, RGBA16F),
            scene: Tex::new(1, 1, RGBA16F),
            fbo,
            copy,
            down,
            motion,
            median,
            scene_prog,
            warp,
        };
        match glGetError() {
            0 => Ok(engine),
            e => Err(format!("GL error 0x{e:x}")),
        }
    }

    pub fn reset(&mut self) {
        self.count = 0;
        self.motion_valid = false;
    }

    /// Masukkan frame video baru. `m` = [a, b, c, d, tx, ty] transformasi koordinat tekstur.
    pub unsafe fn push_frame(&mut self, source: u32, m: [f32; 6], estimate: bool) {
        self.cur ^= 1;
        let (w, h) = (self.width, self.height);

        // 1. salin frame ke tekstur milik kita
        glBindFramebuffer(FRAMEBUFFER, self.fbo);
        glFramebufferTexture2D(FRAMEBUFFER, COLOR_ATTACHMENT0, TEXTURE_2D, self.frames[self.cur].color.id, 0);
        glViewport(0, 0, w, h);
        glUseProgram(self.copy);
        glUniform3f(loc(self.copy, c"uUvX"), m[0], m[2], m[4]);
        glUniform3f(loc(self.copy, c"uUvY"), m[1], m[3], m[5]);
        glActiveTexture(TEXTURE0);
        glBindTexture(if self.external { TEXTURE_EXTERNAL_OES } else { TEXTURE_2D }, source);
        glDrawArrays(TRIANGLES, 0, 3);
        glBindFramebuffer(FRAMEBUFFER, 0);

        // 2. piramida luma
        glUseProgram(self.down);
        let frame = &self.frames[self.cur];
        let mut input = frame.color;
        for level in frame.luma {
            input.bind(0);
            dispatch(level, RGBA8);
            input = level;
        }

        self.count = self.count.saturating_add(1);
        self.motion_valid = false;
        if estimate && self.count >= 2 {
            self.estimate();
        }
    }

    unsafe fn estimate(&mut self) {
        let prev = &self.frames[self.cur ^ 1];
        let cur = &self.frames[self.cur];
        glUseProgram(self.motion);
        for l in (0..LEVELS).rev() {
            let coarsest = l == LEVELS - 1;
            prev.luma[l].bind(0);
            cur.luma[l].bind(1);
            // level terkasar tidak memakai uCoarse, tapi sampler tetap harus valid
            self.field[if coarsest { 0 } else { l + 1 }].bind(2);
            glUniform1i(loc(self.motion, c"uHasCoarse"), i32::from(!coarsest));
            // [terkasar, tengah, terhalus]
            let [wide, mid, fine] = match self.quality {
                0 => [3, 1, 0],
                2 => [5, 2, 2],
                _ => [4, 2, 1],
            };
            let radius = if coarsest { wide } else if l == 0 { fine } else { mid };
            glUniform1i(loc(self.motion, c"uRadius"), radius);
            glUniform1i(loc(self.motion, c"uSubpixel"), i32::from(l == 0 && self.quality > 0));
            dispatch(self.field[l], RGBA16F);
        }
        glUseProgram(self.median);
        self.field[0].bind(0);
        dispatch(self.smoothed, RGBA16F);

        glUseProgram(self.scene_prog);
        self.smoothed.bind(0);
        cur.luma[0].bind(1);
        dispatch(self.scene, RGBA16F);
        self.motion_valid = true;
    }

    /// Gambar frame pada posisi `t` (0 = frame lama, 1 = frame baru).
    pub unsafe fn render(&self, target_fbo: u32, viewport: [i32; 4], uv: [f32; 6], t: f32, mode: i32) {
        glBindFramebuffer(FRAMEBUFFER, target_fbo);
        glClearColor(0.0, 0.0, 0.0, 1.0);
        glClear(COLOR_BUFFER_BIT);
        if self.count == 0 {
            return;
        }
        glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        let cur = &self.frames[self.cur];
        let prev = if self.count >= 2 { &self.frames[self.cur ^ 1] } else { cur };
        glUseProgram(self.warp);
        // uv = rotasi / cermin dari pengguna
        glUniform3f(loc(self.warp, c"uUvX"), uv[0], uv[2], uv[4]);
        glUniform3f(loc(self.warp, c"uUvY"), uv[1], uv[3], uv[5]);
        glUniform1f(loc(self.warp, c"uT"), t);
        glUniform1i(loc(self.warp, c"uMode"), if self.motion_valid { mode } else { MODE_ORIGINAL });
        let luma = cur.luma[0];
        glUniform2f(loc(self.warp, c"uLumaSize"), luma.w as f32, luma.h as f32);
        prev.color.bind(0);
        cur.color.bind(1);
        self.smoothed.bind(2);
        self.scene.bind(3);
        glDrawArrays(TRIANGLES, 0, 3);
    }
}

impl Drop for Engine {
    fn drop(&mut self) {
        unsafe {
            let mut ids = vec![self.smoothed.id, self.scene.id];
            ids.extend(self.field.iter().map(|t| t.id));
            for f in &self.frames {
                ids.push(f.color.id);
                ids.extend(f.luma.iter().map(|t| t.id));
            }
            glDeleteTextures(ids.len() as i32, ids.as_ptr());
            glDeleteFramebuffers(1, &self.fbo);
            for p in [self.copy, self.down, self.motion, self.median, self.scene_prog, self.warp] {
                glDeleteProgram(p);
            }
        }
    }
}
