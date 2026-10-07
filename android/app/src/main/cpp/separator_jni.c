// JNI shim over the app's own onnxruntime: one SepFormer ONNX loaded once,
// then run on short 16 kHz mono patches. The Kotlin side (Separator.kt) owns
// the lifetime; every failure here logs and returns 0/null so a broken
// separator never takes dictation down.
//
// The model contract is the SepFormer export the catalog pins: one input
// named "mix" of shape [1, T], and either one output of shape [1, T, 2]
// (interleaved streams, the WSJ0-2mix export) or two outputs of shape [1, T]
// (the WHAMR export). Both are handled, so a catalog model swap stays a
// file change.
#include <jni.h>
#include <android/log.h>
#include <stdlib.h>
#include <string.h>
#include "onnxruntime_c_api.h"

#define TAG "BlustrokeSeparator"
#define LOG(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)

// One loaded model: the ORT session plus everything it owns.
typedef struct {
    const OrtApi *api;
    OrtEnv *env;
    OrtSessionOptions *options;
    OrtSession *session;
    OrtMemoryInfo *memory;
    char *input;
    size_t output_count;
    char **outputs;
} Separator;

static void free_session(Separator *sep) {
    if (sep == NULL) {
        return;
    }
    if (sep->outputs != NULL) {
        for (size_t i = 0; i < sep->output_count; i++) {
            free(sep->outputs[i]);
        }
        free(sep->outputs);
    }
    free(sep->input);
    if (sep->session != NULL) {
        sep->api->ReleaseSession(sep->session);
    }
    if (sep->options != NULL) {
        sep->api->ReleaseSessionOptions(sep->options);
    }
    if (sep->memory != NULL) {
        sep->api->ReleaseMemoryInfo(sep->memory);
    }
    if (sep->env != NULL) {
        sep->api->ReleaseEnv(sep->env);
    }
    free(sep);
}

// Copies one session name; ORT's allocated string is freed after the copy.
static char *copy_name(const OrtApi *api, OrtAllocator *allocator, char *allocated) {
    if (allocated == NULL) {
        return NULL;
    }
    size_t length = strlen(allocated);
    char *copy = malloc(length + 1);
    if (copy != NULL) {
        memcpy(copy, allocated, length + 1);
    }
    (void)api->AllocatorFree(allocator, allocated);
    return copy;
}

JNIEXPORT jlong JNICALL
Java_com_blustroke_app_NativeSeparator_nativeCreate(JNIEnv *env, jclass clazz, jstring path, jint threads) {
    (void)clazz;
    const char *model_path = (*env)->GetStringUTFChars(env, path, NULL);
    if (model_path == NULL) {
        return 0;
    }
    Separator *sep = calloc(1, sizeof(Separator));
    if (sep == NULL) {
        (*env)->ReleaseStringUTFChars(env, path, model_path);
        return 0;
    }
    sep->api = OrtGetApiBase()->GetApi(ORT_API_VERSION);
    if (sep->api == NULL) {
        LOG("ORT API version mismatch");
        free(sep);
        (*env)->ReleaseStringUTFChars(env, path, model_path);
        return 0;
    }
    const OrtApi *api = sep->api;
    OrtStatus *status = NULL;
    if ((status = api->CreateEnv(ORT_LOGGING_LEVEL_ERROR, "blustroke-separator", &sep->env)) != NULL ||
        (status = api->CreateSessionOptions(&sep->options)) != NULL ||
        (status = api->SetIntraOpNumThreads(sep->options, threads)) != NULL ||
        (status = api->SetInterOpNumThreads(sep->options, 1)) != NULL ||
        (status = api->SetSessionGraphOptimizationLevel(sep->options, ORT_ENABLE_ALL)) != NULL ||
        (status = api->CreateSession(sep->env, model_path, sep->options, &sep->session)) != NULL ||
        (status = api->CreateCpuMemoryInfo(OrtArenaAllocator, OrtMemTypeDefault, &sep->memory)) != NULL) {
        LOG("model load failed: %s", api->GetErrorMessage(status));
        api->ReleaseStatus(status);
        (*env)->ReleaseStringUTFChars(env, path, model_path);
        free_session(sep);
        return 0;
    }
    (*env)->ReleaseStringUTFChars(env, path, model_path);

    OrtAllocator *allocator = NULL;
    if ((status = api->GetAllocatorWithDefaultOptions(&allocator)) != NULL) {
        LOG("allocator failed: %s", api->GetErrorMessage(status));
        api->ReleaseStatus(status);
        free_session(sep);
        return 0;
    }
    size_t inputs = 0;
    if ((status = api->SessionGetInputCount(sep->session, &inputs)) != NULL) {
        LOG("input count failed: %s", api->GetErrorMessage(status));
        api->ReleaseStatus(status);
        free_session(sep);
        return 0;
    }
    if (inputs != 1) {
        LOG("expected one input, got %zu", inputs);
        free_session(sep);
        return 0;
    }
    char *input_name = NULL;
    if ((status = api->SessionGetInputName(sep->session, 0, allocator, &input_name)) != NULL) {
        LOG("input name failed: %s", api->GetErrorMessage(status));
        api->ReleaseStatus(status);
        free_session(sep);
        return 0;
    }
    sep->input = copy_name(api, allocator, input_name);
    if ((status = api->SessionGetOutputCount(sep->session, &sep->output_count)) != NULL) {
        LOG("output count failed: %s", api->GetErrorMessage(status));
        api->ReleaseStatus(status);
        free_session(sep);
        return 0;
    }
    if (sep->output_count != 1 && sep->output_count != 2) {
        LOG("expected one or two outputs, got %zu", sep->output_count);
        free_session(sep);
        return 0;
    }
    sep->outputs = calloc(sep->output_count, sizeof(char *));
    for (size_t i = 0; i < sep->output_count; i++) {
        char *output_name = NULL;
        if ((status = api->SessionGetOutputName(sep->session, i, allocator, &output_name)) != NULL) {
            LOG("output name failed: %s", api->GetErrorMessage(status));
            api->ReleaseStatus(status);
            free_session(sep);
            return 0;
        }
        sep->outputs[i] = copy_name(api, allocator, output_name);
    }
    return (jlong)(intptr_t)sep;
}

// Reads the two streams out of one ORT output: either a single [1, T, 2]
// tensor, interleaved, or two [1, T] tensors. Returns the sample count and
// points [left]/[right] at [owned] (the split copy) or at ORT's buffers.
static size_t read_streams(
    const OrtApi *api,
    size_t output_count,
    OrtValue *const *values,
    float **left,
    float **right,
    float **owned) {
    *left = NULL;
    *right = NULL;
    *owned = NULL;
    OrtStatus *status = NULL;
    OrtTensorTypeAndShapeInfo *info = NULL;
    if ((status = api->GetTensorTypeAndShape(values[0], &info)) != NULL) {
        api->ReleaseStatus(status);
        return 0;
    }
    size_t dims = 0;
    if ((status = api->GetDimensionsCount(info, &dims)) != NULL) {
        api->ReleaseStatus(status);
        api->ReleaseTensorTypeAndShapeInfo(info);
        return 0;
    }
    int64_t sizes[3] = {0, 0, 0};
    if (dims > 3 || (status = api->GetDimensions(info, sizes, dims)) != NULL) {
        if (status != NULL) {
            api->ReleaseStatus(status);
        }
        api->ReleaseTensorTypeAndShapeInfo(info);
        return 0;
    }
    api->ReleaseTensorTypeAndShapeInfo(info);
    if (output_count == 1 && dims == 3 && sizes[2] == 2) {
        float *data = NULL;
        if ((status = api->GetTensorMutableData(values[0], (void **)&data)) != NULL) {
            api->ReleaseStatus(status);
            return 0;
        }
        size_t count = (size_t)sizes[1];
        float *split = malloc(count * 2 * sizeof(float));
        if (split == NULL) {
            return 0;
        }
        for (size_t i = 0; i < count; i++) {
            split[i] = data[2 * i];
            split[count + i] = data[2 * i + 1];
        }
        *left = split;
        *right = split + count;
        *owned = split;
        return count;
    }
    if (output_count == 2 && dims == 2) {
        float *first = NULL;
        float *second = NULL;
        if ((status = api->GetTensorMutableData(values[0], (void **)&first)) != NULL) {
            api->ReleaseStatus(status);
            return 0;
        }
        if ((status = api->GetTensorMutableData(values[1], (void **)&second)) != NULL) {
            api->ReleaseStatus(status);
            return 0;
        }
        *left = first;
        *right = second;
        return (size_t)sizes[1];
    }
    return 0;
}

// Writes [count] floats from [source] into a new Java float array.
static jfloatArray new_floats(JNIEnv *env, const float *source, size_t count) {
    jfloatArray array = (*env)->NewFloatArray(env, (jsize)count);
    if (array != NULL) {
        (*env)->SetFloatArrayRegion(env, array, 0, (jsize)count, source);
    }
    return array;
}

JNIEXPORT jobjectArray JNICALL
Java_com_blustroke_app_NativeSeparator_nativeSeparate(JNIEnv *env, jclass clazz, jlong handle, jfloatArray samples) {
    (void)clazz;
    Separator *sep = (Separator *)(intptr_t)handle;
    if (sep == NULL) {
        return NULL;
    }
    const OrtApi *api = sep->api;
    jsize length = (*env)->GetArrayLength(env, samples);
    if (length <= 0) {
        return NULL;
    }
    float *buffer = malloc((size_t)length * sizeof(float));
    if (buffer == NULL) {
        return NULL;
    }
    (*env)->GetFloatArrayRegion(env, samples, 0, length, buffer);

    OrtStatus *status = NULL;
    int64_t shape[2] = {1, length};
    OrtValue *input = NULL;
    OrtValue *values[2] = {NULL, NULL};
    jobjectArray result = NULL;
    float *owned = NULL;
    float *left = NULL;
    float *right = NULL;
    if ((status = api->CreateTensorWithDataAsOrtValue(
             sep->memory, buffer, (size_t)length * sizeof(float), shape, 2, ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, &input)) != NULL) {
        LOG("input tensor failed: %s", api->GetErrorMessage(status));
        api->ReleaseStatus(status);
        free(buffer);
        return NULL;
    }
    if ((status = api->Run(
             sep->session, NULL, (const char *const *)&sep->input, (const OrtValue *const *)&input, 1,
             (const char *const *)sep->outputs, sep->output_count, values)) != NULL) {
        LOG("run failed: %s", api->GetErrorMessage(status));
        api->ReleaseStatus(status);
        api->ReleaseValue(input);
        free(buffer);
        return NULL;
    }

    size_t count = read_streams(api, sep->output_count, values, &left, &right, &owned);
    if (count > 0 && count <= (size_t)length) {
        jclass floats = (*env)->FindClass(env, "[F");
        result = (*env)->NewObjectArray(env, 2, floats, NULL);
        if (result != NULL) {
            jfloatArray first = new_floats(env, left, count);
            jfloatArray second = new_floats(env, right, count);
            if (first == NULL || second == NULL) {
                result = NULL;
            } else {
                (*env)->SetObjectArrayElement(env, result, 0, first);
                (*env)->SetObjectArrayElement(env, result, 1, second);
            }
        }
    } else {
        LOG("unexpected model output shape");
    }

    free(owned);
    for (size_t i = 0; i < sep->output_count; i++) {
        if (values[i] != NULL) {
            api->ReleaseValue(values[i]);
        }
    }
    api->ReleaseValue(input);
    free(buffer);
    return result;
}

JNIEXPORT void JNICALL
Java_com_blustroke_app_NativeSeparator_nativeRelease(JNIEnv *env, jclass clazz, jlong handle) {
    (void)env;
    (void)clazz;
    free_session((Separator *)(intptr_t)handle);
}
