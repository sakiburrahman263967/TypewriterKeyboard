#![allow(non_snake_case)]
//! JNI surface for `com.example.twkb.NativeBridge` (a Kotlin `object`).

use crate::engine::Engine;
use jni::objects::{JObject, JString};
use jni::sys::{jfloatArray, jint, jintArray, jlong, jobjectArray, jstring};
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
    env.new_string(eng(h).layout_name())
        .map(|s| s.into_raw())
        .unwrap_or(null_mut())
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
    env.new_string(action)
        .map(|s| s.into_raw())
        .unwrap_or(null_mut())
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
