#include <jni.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>
#include <time.h>
#include "quickjs.h"

#define HEAP_BYTES (16 * 1024 * 1024)
#define STACK_BYTES (512 * 1024)
#define SOURCE_BYTES (128 * 1024)
#define MESSAGE_BYTES (64 * 1024)
#define CPU_MILLIS 300
#define WALL_MILLIS 600

typedef struct {
    int64_t cpu_start;
    int64_t wall_start;
    bool exceeded;
} EvaluationBudget;

static int64_t millis(clockid_t clock) {
    struct timespec time;
    if (clock_gettime(clock, &time) != 0) {
        return -1;
    }
    return (int64_t) time.tv_sec * 1000 + time.tv_nsec / 1000000;
}

static int check_budget(JSRuntime *runtime, void *opaque) {
    (void) runtime;
    EvaluationBudget *budget = opaque;
    const int64_t cpu = millis(CLOCK_THREAD_CPUTIME_ID);
    const int64_t wall = millis(CLOCK_MONOTONIC);
    budget->exceeded = budget->exceeded || cpu < 0 || wall < 0 ||
                       cpu - budget->cpu_start >= CPU_MILLIS ||
                       wall - budget->wall_start >= WALL_MILLIS;
    return budget->exceeded;
}

static char *copy_input(JNIEnv *env, jbyteArray array, jsize length) {
    char *copy = malloc((size_t) length + 1);
    if (copy == NULL) {
        return NULL;
    }
    (*env)->GetByteArrayRegion(env, array, 0, length, (jbyte *) copy);
    copy[length] = '\0';
    if ((*env)->ExceptionCheck(env)) {
        free(copy);
        return NULL;
    }
    return copy;
}

static void fail(JNIEnv *env, const char *message) {
    if ((*env)->ExceptionCheck(env)) {
        return;
    }
    jclass cls = (*env)->FindClass(env, "java/lang/IllegalStateException");
    if (cls != NULL) {
        (*env)->ThrowNew(env, cls, message);
    }
}

JNIEXPORT jbyteArray JNICALL
Java_com_water_widget_wplug_runtime_QuickJsNative_evaluate(
        JNIEnv *env, jobject receiver, jbyteArray source, jbyteArray input) {
    (void) receiver;
    if (source == NULL || input == NULL) {
        fail(env, "missing input");
        return NULL;
    }
    const jsize source_length = (*env)->GetArrayLength(env, source);
    const jsize input_length = (*env)->GetArrayLength(env, input);
    if (source_length <= 0 || source_length > SOURCE_BYTES ||
        input_length <= 0 || input_length > MESSAGE_BYTES) {
        fail(env, "input too large");
        return NULL;
    }

    char *script = copy_input(env, source, source_length);
    char *event = (*env)->ExceptionCheck(env) ? NULL : copy_input(env, input, input_length);
    JSRuntime *runtime = NULL;
    JSContext *ctx = NULL;
    JSValue evaluated = JS_UNDEFINED;
    JSValue callback = JS_UNDEFINED;
    JSValue argument = JS_UNDEFINED;
    JSValue result = JS_UNDEFINED;
    JSValue json = JS_UNDEFINED;
    const char *utf8 = NULL;
    jbyteArray output = NULL;
    const char *error = "engine unavailable";
    EvaluationBudget budget = {
        .cpu_start = millis(CLOCK_THREAD_CPUTIME_ID),
        .wall_start = millis(CLOCK_MONOTONIC),
    };

    if (script == NULL || event == NULL || budget.cpu_start < 0 || budget.wall_start < 0) {
        goto cleanup;
    }
    runtime = JS_NewRuntime();
    if (runtime == NULL) {
        goto cleanup;
    }
    JS_SetMemoryLimit(runtime, HEAP_BYTES);
    JS_SetMaxStackSize(runtime, STACK_BYTES);
    JS_SetInterruptHandler(runtime, check_budget, &budget);
    JS_SetCanBlock(runtime, false);
    ctx = JS_NewContext(runtime);
    if (ctx == NULL) {
        goto cleanup;
    }

    error = "invalid event JSON";
    argument = JS_ParseJSON(ctx, event, (size_t) input_length, "event.json");
    if (JS_IsException(argument)) {
        goto cleanup;
    }
    error = "script evaluation failed";
    evaluated = JS_Eval(ctx, script, (size_t) source_length, "entry.js", JS_EVAL_TYPE_GLOBAL);
    if (JS_IsException(evaluated)) {
        goto cleanup;
    }
    error = "onEvent is missing";
    callback = JS_Eval(ctx, "onEvent", 7, "entry.js", JS_EVAL_TYPE_GLOBAL);
    if (!JS_IsFunction(ctx, callback)) {
        goto cleanup;
    }
    error = "onEvent failed";
    result = JS_Call(ctx, callback, JS_UNDEFINED, 1, &argument);
    if (JS_IsException(result)) {
        goto cleanup;
    }
    error = "onEvent must return JSON synchronously";
    if (JS_IsPromise(result)) {
        goto cleanup;
    }
    json = JS_JSONStringify(ctx, result, JS_UNDEFINED, JS_UNDEFINED);
    if (!JS_IsString(json)) {
        goto cleanup;
    }

    error = "result too large";
    size_t length = 0;
    utf8 = JS_ToCStringLen(ctx, &length, json);
    if (utf8 == NULL || length > MESSAGE_BYTES || check_budget(runtime, &budget)) {
        goto cleanup;
    }
    error = "engine unavailable";
    output = (*env)->NewByteArray(env, (jsize) length);
    if (output != NULL) {
        (*env)->SetByteArrayRegion(env, output, 0, (jsize) length, (const jbyte *) utf8);
    }

cleanup:
    if (ctx != NULL) {
        if (utf8 != NULL) {
            JS_FreeCString(ctx, utf8);
        }
        JS_FreeValue(ctx, json);
        JS_FreeValue(ctx, result);
        JS_FreeValue(ctx, argument);
        JS_FreeValue(ctx, callback);
        JS_FreeValue(ctx, evaluated);
        JS_FreeContext(ctx);
    }
    if (runtime != NULL) {
        JS_FreeRuntime(runtime);
    }
    free(event);
    free(script);
    if (output == NULL) {
        fail(env, budget.exceeded ? "evaluation deadline exceeded" : error);
    }
    return output;
}
