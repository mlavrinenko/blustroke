#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include "tinyasr.h"

#define JNI(name) Java_com_blustroke_app_TinyAsrNative_##name

typedef struct {
    tinyasr_models *model;
    tinyasr_session *session;
} Engine;

static void fail(JNIEnv *env, const char *reason) {
    jclass cls = (*env)->FindClass(env, "java/lang/IllegalStateException");
    if (cls) (*env)->ThrowNew(env, cls, reason);
}

JNIEXPORT jlong JNICALL JNI(load)(JNIEnv *env, jobject self, jstring asr, jstring vad) {
    const char *a = (*env)->GetStringUTFChars(env, asr, NULL);
    if (!a) return 0;
    const char *v = (*env)->GetStringUTFChars(env, vad, NULL);
    char error[512] = "TinyASR allocation failed";
    Engine *engine = calloc(1, sizeof(Engine));
    if (engine && v) engine->model = tinyasr_load_file(a, v, error, sizeof(error));
    (*env)->ReleaseStringUTFChars(env, asr, a);
    if (v) (*env)->ReleaseStringUTFChars(env, vad, v);
    if (!engine || !engine->model) {
        free(engine);
        if (v) fail(env, error);
        return 0;
    }
    return (jlong)engine;
}

JNIEXPORT void JNICALL JNI(reset)(JNIEnv *env, jobject self, jlong handle, jstring language, jint beam) {
    Engine *e = (Engine *)handle;
    const char *lang = (*env)->GetStringUTFChars(env, language, NULL);
    if (!lang) return;
    char error[512];
    tinyasr_session_free(e->session);
    e->session = tinyasr_session_new(e->model, lang, NULL, beam, 0, error, sizeof(error));
    (*env)->ReleaseStringUTFChars(env, language, lang);
    if (!e->session) fail(env, error);
}

// TinyASR returns borrowed UTF-8, not JNI modified UTF-8. Copy before the next call.
JNIEXPORT jbyteArray JNICALL JNI(step)(JNIEnv *env, jobject self, jlong handle, jfloatArray audio) {
    Engine *e = (Engine *)handle;
    const char *json;
    if (audio) {
        jsize size = (*env)->GetArrayLength(env, audio);
        jfloat *pcm = (*env)->GetFloatArrayElements(env, audio, NULL);
        if (!pcm) return NULL;
        json = tinyasr_session_push(e->session, pcm, size);
        (*env)->ReleaseFloatArrayElements(env, audio, pcm, JNI_ABORT);
    } else {
        json = tinyasr_session_finish(e->session);
    }
    if (!json) {
        fail(env, "TinyASR session unavailable");
        return NULL;
    }
    jsize n = (jsize)strlen(json);
    jbyteArray result = (*env)->NewByteArray(env, n);
    if (result) (*env)->SetByteArrayRegion(env, result, 0, n, (const jbyte *)json);
    return result;
}

JNIEXPORT void JNICALL JNI(release)(JNIEnv *env, jobject self, jlong handle) {
    Engine *e = (Engine *)handle;
    tinyasr_session_free(e->session);
    tinyasr_free(e->model);
    free(e);
}
