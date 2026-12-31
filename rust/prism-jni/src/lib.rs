use std::collections::HashMap;
use std::sync::{Mutex, OnceLock};
use std::time::Duration;

use jni::objects::{Global, JClass, JObject, JString, JValue};
use jni::sys::{jboolean, jint, jlong, JNI_FALSE, JNI_TRUE};
use jni::{jni_sig, jni_str, Env, EnvUnowned, JavaVM};
use prism_engine::{
    DownloadHandle, DownloadRequest, DownloadState, Engine, EngineConfig, MediaRequest,
    ResumeState,
};
use tokio::runtime::Runtime;

struct PrismRuntime {
    rt: Runtime,
    engine: Engine,
    jobs: Mutex<HashMap<i64, DownloadHandle>>,
    resumes: Mutex<HashMap<i64, ResumeState>>,
}

static RUNTIME: OnceLock<PrismRuntime> = OnceLock::new();

fn get_runtime(max_connections: u8) -> &'static PrismRuntime {
    RUNTIME.get_or_init(|| {
        let rt = tokio::runtime::Builder::new_multi_thread()
            .enable_all()
            .worker_threads(4)
            .build()
            .expect("failed to create tokio runtime");
        let mut cfg = EngineConfig::default();
        if max_connections > 0 {
            cfg.default_connections = max_connections;
            cfg.max_connections_cap = max_connections.max(16);
        }
        let engine = Engine::new(cfg);
        PrismRuntime {
            rt,
            engine,
            jobs: Mutex::new(HashMap::new()),
            resumes: Mutex::new(HashMap::new()),
        }
    })
}

fn state_code(state: DownloadState) -> jint {
    match state {
        DownloadState::Probing => 0,
        DownloadState::Downloading => 1,
        DownloadState::Finalizing => 2,
        DownloadState::Merging => 3,
        DownloadState::Paused => 4,
        DownloadState::Completed => 5,
        DownloadState::Failed => 6,
        DownloadState::Cancelled => 7,
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_lagradost_cloudstream3_utils_downloader_PrismBridge_nativeInit<'local>(
    mut unowned_env: EnvUnowned<'local>,
    _class: JClass<'local>,
    context: JObject<'local>,
    max_connections: jint,
) -> jboolean {
    let res = unowned_env
        .with_env(|env| -> jni::errors::Result<jboolean> {
            #[cfg(target_os = "android")]
            {
                if !context.is_null() {
                    let _ = rustls_platform_verifier::android::init_with_env(env, context);
                }
            }
            let _ = env;
            let conns = max_connections.clamp(1, 32) as u8;
            let _ = get_runtime(conns);
            Ok(JNI_TRUE)
        })
        .into_outcome();
    match res {
        jni::Outcome::Ok(v) => v,
        _ => JNI_FALSE,
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_lagradost_cloudstream3_utils_downloader_PrismBridge_nativeStartDownload<'local>(
    mut unowned_env: EnvUnowned<'local>,
    _class: JClass<'local>,
    job_id: jlong,
    request_json: JString<'local>,
    is_media: jboolean,
    try_resume: jboolean,
    callback: JObject<'local>,
) -> jboolean {
    let res = unowned_env
        .with_env(|env| -> jni::errors::Result<jboolean> {
            let req_str: String = request_json.try_to_string(env)?;
            let cb_ref = env.new_global_ref(callback)?;
            let jvm = env.get_java_vm()?;

            let runtime = get_runtime(3);
            let resume = if try_resume == JNI_TRUE {
                runtime.resumes.lock().ok().and_then(|mut m| m.remove(&job_id))
            } else {
                None
            };

            let handle_res: Result<DownloadHandle, String> = runtime.rt.block_on(async {
                if is_media == JNI_TRUE {
                    let req: MediaRequest = serde_json::from_str(&req_str)
                        .map_err(|e| format!("invalid MediaRequest: {e}"))?;
                    Ok(runtime.engine.start_media(req, resume, vec![]))
                } else {
                    let req: DownloadRequest = serde_json::from_str(&req_str)
                        .map_err(|e| format!("invalid DownloadRequest: {e}"))?;
                    Ok(runtime.engine.start(req, resume, vec![]))
                }
            });

            let handle = match handle_res {
                Ok(h) => h,
                Err(err) => {
                    notify_complete(&jvm, &cb_ref, false, None, Some(&err));
                    return Ok(JNI_FALSE);
                }
            };

            let observer = handle.clone();
            if let Ok(mut jobs) = runtime.jobs.lock() {
                jobs.insert(job_id, handle.clone());
            }

            runtime.rt.spawn(async move {
                let mut ticker = tokio::time::interval(Duration::from_millis(500));
                loop {
                    ticker.tick().await;
                    let snap = observer.snapshot();
                    notify_progress(
                        &jvm,
                        &cb_ref,
                        snap.downloaded as i64,
                        snap.total.map(|t| t as i64).unwrap_or(-1),
                        snap.speed as i64,
                        state_code(snap.state),
                    );
                    if snap.state.is_terminal() {
                        break;
                    }
                }

                match handle.wait().await {
                    Ok(done) => {
                        let path_str = done.path.to_string_lossy().to_string();
                        notify_complete(&jvm, &cb_ref, true, Some(&path_str), None);
                    }
                    Err(err) => {
                        let msg = err.to_string();
                        notify_complete(&jvm, &cb_ref, false, None, Some(&msg));
                    }
                }

                if let Ok(mut jobs) = get_runtime(3).jobs.lock() {
                    jobs.remove(&job_id);
                }
            });

            Ok(JNI_TRUE)
        })
        .into_outcome();

    match res {
        jni::Outcome::Ok(v) => v,
        _ => JNI_FALSE,
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_lagradost_cloudstream3_utils_downloader_PrismBridge_nativePause<'local>(
    _env: EnvUnowned<'local>,
    _class: JClass<'local>,
    job_id: jlong,
) -> jboolean {
    let runtime = get_runtime(3);
    let handle = runtime.jobs.lock().ok().and_then(|mut m| m.remove(&job_id));
    let Some(handle) = handle else {
        return JNI_FALSE;
    };
    let ok = runtime.rt.block_on(async {
        match handle.pause().await {
            Some(state) => {
                if let Ok(mut resumes) = runtime.resumes.lock() {
                    resumes.insert(job_id, state);
                }
                true
            }
            None => false,
        }
    });
    if ok { JNI_TRUE } else { JNI_FALSE }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_lagradost_cloudstream3_utils_downloader_PrismBridge_nativeCancel<'local>(
    _env: EnvUnowned<'local>,
    _class: JClass<'local>,
    job_id: jlong,
    delete_file: jboolean,
) -> jboolean {
    let runtime = get_runtime(3);
    let handle = runtime.jobs.lock().ok().and_then(|mut m| m.remove(&job_id));
    if let Ok(mut resumes) = runtime.resumes.lock() {
        resumes.remove(&job_id);
    }
    let Some(handle) = handle else {
        return JNI_FALSE;
    };
    let del = delete_file == JNI_TRUE;
    handle.cancel(del);
    JNI_TRUE
}

fn notify_progress(
    jvm: &JavaVM,
    cb: &Global<JObject<'static>>,
    downloaded: i64,
    total: i64,
    speed: i64,
    state: jint,
) {
    let _ = jvm.attach_current_thread(|env: &mut Env| -> jni::errors::Result<()> {
        let _ = env.call_method(
            cb.as_obj(),
            jni_str!("onProgress"),
            jni_sig!((long, long, long, int) -> void),
            &[
                JValue::Long(downloaded),
                JValue::Long(total),
                JValue::Long(speed),
                JValue::Int(state),
            ],
        );
        Ok(())
    });
}

fn notify_complete(
    jvm: &JavaVM,
    cb: &Global<JObject<'static>>,
    success: bool,
    path: Option<&str>,
    error: Option<&str>,
) {
    let _ = jvm.attach_current_thread(|env: &mut Env| -> jni::errors::Result<()> {
        let j_path: JObject = match path {
            Some(s) => env.new_string(s)?.into(),
            None => JObject::null(),
        };
        let j_err: JObject = match error {
            Some(s) => env.new_string(s)?.into(),
            None => JObject::null(),
        };
        let _ = env.call_method(
            cb.as_obj(),
            jni_str!("onComplete"),
            jni_sig!((boolean, java.lang.String, java.lang.String) -> void),
            &[
                JValue::Bool(success),
                JValue::Object(&j_path),
                JValue::Object(&j_err),
            ],
        );
        Ok(())
    });
}
