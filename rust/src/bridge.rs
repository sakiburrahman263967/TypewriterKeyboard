#![allow(non_snake_case)]
//! JNI surface for `com.example.twkb.NativeBridge` (a Kotlin `object`).

use crate::engine::Engine;
use jni::objects::{JObject, JString};
use jni::sys::{jboolean, jfloatArray, jint, jintArray, jlong, jobjectArray, jstring};
use jni::JNIEnv;
use std::ptr::null_mut;

fn eng<'a>(h: jlong) -> &'a mut Engine {
    // SAFETY: `h` always comes from nativeCreate and is used from one thread
    // (the IME main thread) until nativeDestroy.
    unsafe { &mut *(h as *mut Engine) }
}

fn float_array(env: &mut JNIEnv, v: &[f32]) -> jfloatArray {
    match env.new_float_array(v.len() as i32) {
        Ok(a) => {
            if env.set_float_array_region(&a, 0, v).is_err() {
                return null_mut();
            }
            a.into_raw()
        }
        Err(_) => null_mut(),
    }
}

fn to_jstring(env: JNIEnv, s: String) -> jstring {
    env.new_string(s).map(|js| js.into_raw()).unwrap_or(null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeCreate(
    _env: JNIEnv,
    _this: JObject,
) -> jlong {
    Box::into_raw(Box::new(Engine::new())) as jlong
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeDestroy(
    _env: JNIEnv,
    _this: JObject,
    h: jlong,
) {
    if h != 0 {
        unsafe { drop(Box::from_raw(h as *mut Engine)) };
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeAddLayout(
    mut env: JNIEnv,
    _this: JObject,
    h: jlong,
    json: JString,
) -> jint {
    let s: String = match env.get_string(&json) {
        Ok(s) => s.into(),
        Err(_) => return -1,
    };
    match eng(h).add_layout(&s) {
        Ok(i) => i as jint,
        Err(_) => -1,
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeLayoutCount(
    _env: JNIEnv,
    _this: JObject,
    h: jlong,
) -> jint {
    eng(h).layout_count() as jint
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeCurrentIndex(
    _env: JNIEnv,
    _this: JObject,
    h: jlong,
) -> jint {
    eng(h).current_index() as jint
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeLayoutName(
    env: JNIEnv,
    _this: JObject,
    h: jlong,
) -> jstring {
    to_jstring(env, eng(h).layout_name())
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeSetLayout(
    _env: JNIEnv,
    _this: JObject,
    h: jlong,
    idx: jint,
) {
    if idx >= 0 {
        eng(h).set_layout(idx as usize);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeResize(
    mut env: JNIEnv,
    _this: JObject,
    h: jlong,
    w: f32,
    hh: f32,
    top: f32,
    pad: f32,
) -> jfloatArray {
    let v = eng(h).resize(w, hh, top, pad);
    float_array(&mut env, &v)
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeRects(
    mut env: JNIEnv,
    _this: JObject,
    h: jlong,
) -> jfloatArray {
    let v = eng(h).rects_flat();
    float_array(&mut env, &v)
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeLabels(
    mut env: JNIEnv,
    _this: JObject,
    h: jlong,
) -> jobjectArray {
    let labels = eng(h).labels();
    let arr = match env.new_object_array(labels.len() as i32, "java/lang/String", JObject::null()) {
        Ok(a) => a,
        Err(_) => return null_mut(),
    };
    for (i, s) in labels.iter().enumerate() {
        if let Ok(js) = env.new_string(s) {
            let _ = env.set_object_array_element(&arr, i as i32, js);
        }
    }
    arr.into_raw()
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeKinds(
    env: JNIEnv,
    _this: JObject,
    h: jlong,
) -> jintArray {
    let v = eng(h).kinds();
    match env.new_int_array(v.len() as i32) {
        Ok(a) => {
            if env.set_int_array_region(&a, 0, &v).is_err() {
                return null_mut();
            }
            a.into_raw()
        }
        Err(_) => null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeHitTest(
    _env: JNIEnv,
    _this: JObject,
    h: jlong,
    x: f32,
    y: f32,
) -> jint {
    eng(h).hit_test(x, y)
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativePress(
    env: JNIEnv,
    _this: JObject,
    h: jlong,
    idx: jint,
    now_ms: jlong,
) -> jstring {
    let action = eng(h).press(idx, now_ms);
    to_jstring(env, action)
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeSubLabels(
    mut env: JNIEnv,
    _this: JObject,
    h: jlong,
) -> jobjectArray {
    let labels = eng(h).sub_labels();
    let arr = match env.new_object_array(labels.len() as i32, "java/lang/String", JObject::null()) {
        Ok(a) => a,
        Err(_) => return null_mut(),
    };
    for (i, s) in labels.iter().enumerate() {
        if let Ok(js) = env.new_string(s) {
            let _ = env.set_object_array_element(&arr, i as i32, js);
        }
    }
    arr.into_raw()
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeShiftState(
    _env: JNIEnv,
    _this: JObject,
    h: jlong,
) -> jint {
    eng(h).shift_code()
}

// --- Vellum Voice Writer JNI Surface ---

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeGetVoiceSettings(
    env: JNIEnv,
    _this: JObject,
    h: jlong,
) -> jstring {
    to_jstring(env, eng(h).voice.settings_json())
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeSetVoiceSettings(
    mut env: JNIEnv,
    _this: JObject,
    h: jlong,
    json: JString,
) -> jboolean {
    let s: String = match env.get_string(&json) {
        Ok(s) => s.into(),
        Err(_) => return 0,
    };
    if eng(h).voice.update_settings_json(&s).is_ok() {
        1
    } else {
        0
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeVoiceModeLabel(
    env: JNIEnv,
    _this: JObject,
    h: jlong,
) -> jstring {
    to_jstring(env, eng(h).voice_mode_label())
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeCycleOutputMode(
    env: JNIEnv,
    _this: JObject,
    h: jlong,
) -> jstring {
    eng(h).voice.cycle_output_mode();
    to_jstring(env, eng(h).voice_mode_label())
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeToggleAutoCorrect(
    _env: JNIEnv,
    _this: JObject,
    h: jlong,
) -> jboolean {
    if eng(h).voice.toggle_auto_correct() {
        1
    } else {
        0
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeProcessVoiceLocal(
    mut env: JNIEnv,
    _this: JObject,
    h: jlong,
    transcript: JString,
    existingDraft: JString,
) -> jstring {
    let t: String = env.get_string(&transcript).map(Into::into).unwrap_or_default();
    let d: String = env.get_string(&existingDraft).map(Into::into).unwrap_or_default();
    let json = eng(h).process_voice_local_json(&t, &d);
    to_jstring(env, json)
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeBuildGeminiPipelineTask(
    mut env: JNIEnv,
    _this: JObject,
    h: jlong,
    transcript: JString,
) -> jstring {
    let t: String = env.get_string(&transcript).map(Into::into).unwrap_or_default();
    let json = eng(h).build_gemini_pipeline_task_json(&t);
    to_jstring(env, json)
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeApplyGeminiPipelineResponse(
    mut env: JNIEnv,
    _this: JObject,
    h: jlong,
    transcript: JString,
    rawResponse: JString,
    existingDraft: JString,
) -> jstring {
    let t: String = env.get_string(&transcript).map(Into::into).unwrap_or_default();
    let r: String = env.get_string(&rawResponse).map(Into::into).unwrap_or_default();
    let d: String = env.get_string(&existingDraft).map(Into::into).unwrap_or_default();
    let json = eng(h).apply_gemini_pipeline_response_json(&t, &r, &d);
    to_jstring(env, json)
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeBuildGeminiTranscribeTask(
    mut env: JNIEnv,
    _this: JObject,
    h: jlong,
    audioBase64: JString,
    mimeType: JString,
) -> jstring {
    let a: String = env.get_string(&audioBase64).map(Into::into).unwrap_or_default();
    let m: String = env.get_string(&mimeType).map(Into::into).unwrap_or_default();
    let json = eng(h).build_gemini_transcribe_task_json(&a, &m);
    to_jstring(env, json)
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeExtractGeminiText(
    mut env: JNIEnv,
    _this: JObject,
    rawResponse: JString,
) -> jstring {
    let r: String = env.get_string(&rawResponse).map(Into::into).unwrap_or_default();
    let out = crate::gemini::extract_gemini_text(&r).unwrap_or_default();
    to_jstring(env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeConvertBanglish(
    mut env: JNIEnv,
    _this: JObject,
    h: jlong,
    text: JString,
) -> jstring {
    let t: String = env.get_string(&text).map(Into::into).unwrap_or_default();
    let out = eng(h).convert_banglish_to_bn(&t);
    to_jstring(env, out)
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativePushContextMessage(
    mut env: JNIEnv,
    _this: JObject,
    h: jlong,
    msg: JString,
) {
    let m: String = env.get_string(&msg).map(Into::into).unwrap_or_default();
    eng(h).voice.push_context_message(&m);
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeVoiceHistoryJson(
    env: JNIEnv,
    _this: JObject,
    h: jlong,
) -> jstring {
    let json = serde_json::to_string(&eng(h).voice.history).unwrap_or_else(|_| "[]".into());
    to_jstring(env, json)
}

// --- Banglish / auto-correct / suggestions ---

fn jstr(env: &mut JNIEnv, s: &JString) -> String {
    env.get_string(s).map(Into::into).unwrap_or_default()
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeLayoutId(
    env: JNIEnv,
    _this: JObject,
    h: jlong,
) -> jstring {
    to_jstring(env, eng(h).layout_id())
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeLayoutIsPhonetic(
    _env: JNIEnv,
    _this: JObject,
    h: jlong,
) -> jboolean {
    if eng(h).layout_is_phonetic() {
        1
    } else {
        0
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeLayoutsJson(
    env: JNIEnv,
    _this: JObject,
    h: jlong,
) -> jstring {
    to_jstring(env, eng(h).layouts_json())
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeSetNumberRow(
    _env: JNIEnv,
    _this: JObject,
    h: jlong,
    show: jboolean,
) {
    eng(h).set_show_number_row(show != 0);
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeBanglishCandidates(
    mut env: JNIEnv,
    _this: JObject,
    h: jlong,
    word: JString,
) -> jstring {
    let w = jstr(&mut env, &word);
    to_jstring(env, eng(h).banglish_candidates_json(&w))
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeEnglishSuggestions(
    mut env: JNIEnv,
    _this: JObject,
    h: jlong,
    prefix: JString,
    max: jint,
) -> jstring {
    let p = jstr(&mut env, &prefix);
    to_jstring(env, eng(h).english_suggestions_json(&p, max.max(1) as usize))
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeCorrectTypedLine(
    mut env: JNIEnv,
    _this: JObject,
    h: jlong,
    line: JString,
    finalize: jboolean,
) -> jstring {
    let l = jstr(&mut env, &line);
    to_jstring(env, eng(h).correct_typed_line(&l, finalize != 0))
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeCorrectWord(
    mut env: JNIEnv,
    _this: JObject,
    h: jlong,
    word: JString,
) -> jstring {
    let w = jstr(&mut env, &word);
    to_jstring(env, eng(h).correct_word(&w))
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeAutoShift(
    _env: JNIEnv,
    _this: JObject,
    h: jlong,
    on: jboolean,
) {
    eng(h).auto_shift(on != 0);
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativePickBestCandidate(
    mut env: JNIEnv,
    _this: JObject,
    h: jlong,
    json: JString,
) -> jint {
    let j = jstr(&mut env, &json);
    eng(h).pick_best_candidate(&j)
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeBuildGeminiTranscribeFallbackTask(
    mut env: JNIEnv,
    _this: JObject,
    h: jlong,
    audioBase64: JString,
    mimeType: JString,
) -> jstring {
    let a = jstr(&mut env, &audioBase64);
    let m = jstr(&mut env, &mimeType);
    to_jstring(env, eng(h).build_gemini_transcribe_fallback_task_json(&a, &m))
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeRomanize(
    mut env: JNIEnv,
    _this: JObject,
    text: JString,
) -> jstring {
    let t = jstr(&mut env, &text);
    to_jstring(env, crate::romanize::romanize(&t))
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeBaseRowCount(
    _env: JNIEnv,
    _this: JObject,
    h: jlong,
) -> jint {
    eng(h).base_row_count() as jint
}

#[no_mangle]
pub extern "system" fn Java_com_example_twkb_NativeBridge_nativeSetSkippedLayouts(
    mut env: JNIEnv,
    _this: JObject,
    h: jlong,
    ids_json: JString,
) {
    let json: String = env.get_string(&ids_json).map(|s| s.into()).unwrap_or_default();
    let ids: Vec<String> = serde_json::from_str(&json).unwrap_or_default();
    eng(h).set_skipped_layouts(ids);
}
