// LumaPlay extensions for HarlonWang/quickjs-wrapper. See Apache-2.0.txt.
// Included by quickjs_wrapper.cpp to share the wrapper's JNI exception handlers.
extern "C" JSValue luma_module_namespace(JSContext *, JSModuleDef *);
extern "C" int luma_rename_module(JSContext *, JSModuleDef *, const char *);

// Bytecode may have been compiled under a different name. The following
// JavaScript import uses the caller's name and must find the same module.
static int setBytecodeName(JSContext *ctx, JSModuleDef *module, const char *name) {
    if (luma_rename_module(ctx, module, name) < 0) return -1;
    JSValue meta = JS_GetImportMeta(ctx, module);
    if (JS_IsException(meta)) return -1;
    string url = strchr(name, ':') ? string(name) : string("file://") + name;
    int status = JS_SetPropertyStr(ctx, meta, "url", JS_NewString(ctx, url.c_str()));
    if (status >= 0) status = JS_SetPropertyStr(ctx, meta, "main", JS_FALSE);
    JS_FreeValue(ctx, meta);
    return status;
}

static int publishExport(JSContext *ctx, JSModuleDef *module, const char *name) {
    JSValue ns = luma_module_namespace(ctx, module);
    if (JS_IsException(ns)) return -1;
    JSValue value = JS_GetPropertyStr(ctx, ns, name);
    JS_FreeValue(ctx, ns);
    if (JS_IsException(value)) return -1;
    // Import-only modules must leave the previously selected export intact.
    if (JS_IsUndefined(value)) return 0;
    if (JS_IsFunction(ctx, value)) {
        JSValue factory = value;
        value = JS_Call(ctx, factory, JS_UNDEFINED, 0, nullptr);
        JS_FreeValue(ctx, factory);
        if (JS_IsException(value)) return -1;
    }
    JSValue global = JS_GetGlobalObject(ctx);
    int status = JS_SetPropertyStr(ctx, global, "__JS_SPIDER__", value);
    JS_FreeValue(ctx, global);
    return status;
}

jobject QuickJSWrapper::runCompiled(JNIEnv *env, jobject thiz, JSValue compiled,
                                   jstring bytecodeName, jstring exportName) {
    if (JS_IsException(compiled) || JS_ResolveModule(context, compiled) < 0) {
        JS_FreeValue(context, compiled);
        throwJSException(env, context);
        return nullptr;
    }
    JSModuleDef *module = JS_VALUE_GET_TAG(compiled) == JS_TAG_MODULE
        ? static_cast<JSModuleDef *>(JS_VALUE_GET_PTR(compiled)) : nullptr;
    if (module && bytecodeName) {
        const char *name = env->GetStringUTFChars(bytecodeName, nullptr);
        int status = name ? setBytecodeName(context, module, name) : -1;
        if (name) env->ReleaseStringUTFChars(bytecodeName, name);
        if (status < 0) {
            JS_FreeValue(context, compiled);
            throwJSException(env, context);
            return nullptr;
        }
    }

    // JS_EvalFunction consumes compiled. On successful evaluation QuickJS
    // retains the module in the context's loaded_modules list.
    JSValue result = JS_EvalFunction(context, compiled);
    if (JS_IsException(result)) {
        throwJSException(env, context);
        return nullptr;
    }
    if (!executePendingJobLoop(env, runtime, context)) {
        JS_FreeValue(context, result);
        return nullptr;
    }
    if (module) {
        const char *name = exportName ? env->GetStringUTFChars(exportName, nullptr) : "default";
        int status = name ? publishExport(context, module, name) : -1;
        if (name && exportName) env->ReleaseStringUTFChars(exportName, name);
        if (status < 0) {
            JS_FreeValue(context, result);
            throwJSException(env, context);
            return nullptr;
        }
    }
    JSValue global = JS_GetGlobalObject(context);
    jobject object = toJavaObject(env, thiz, global, result);
    JS_FreeValue(context, global);
    return object;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_whl_quickjs_wrapper_QuickJSContext_contains(JNIEnv *env, jobject, jlong context,
                                                    jlong value, jstring key) {
    JSContext *ctx = reinterpret_cast<QuickJSWrapper *>(context)->context;
    if (!key) return JNI_FALSE;
    const char *name = env->GetStringUTFChars(key, nullptr);
    if (!name) return JNI_FALSE;
    JSAtom atom = JS_NewAtom(ctx, name);
    env->ReleaseStringUTFChars(key, name);
    JSValue obj = JS_MKPTR(JS_TAG_OBJECT, reinterpret_cast<void *>(value));
    int result = atom == JS_ATOM_NULL ? -1 : JS_HasProperty(ctx, obj, atom);
    JS_FreeAtom(ctx, atom);
    if (result < 0) throwJSException(env, ctx);
    return result > 0;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_whl_quickjs_wrapper_QuickJSContext_getKeys(JNIEnv *env, jobject, jlong context,
                                                   jlong value) {
    auto wrapper = reinterpret_cast<QuickJSWrapper *>(context);
    JSContext *ctx = wrapper->context;
    JSValue obj = JS_MKPTR(JS_TAG_OBJECT, reinterpret_cast<void *>(value));
    JSPropertyEnum *keys;
    uint32_t count;
    if (JS_GetOwnPropertyNames(ctx, &keys, &count, obj, JS_GPN_STRING_MASK | JS_GPN_ENUM_ONLY) < 0) {
        throwJSException(env, ctx);
        return nullptr;
    }
    auto result = env->NewObjectArray(count, wrapper->stringClass, nullptr);
    for (uint32_t i = 0; i < count; ++i) {
        if (result && !env->ExceptionCheck()) {
            const char *name = JS_AtomToCString(ctx, keys[i].atom);
            if (name) {
                jstring key = env->NewStringUTF(name);
                JS_FreeCString(ctx, name);
                if (key) {
                    env->SetObjectArrayElement(result, i, key);
                    env->DeleteLocalRef(key);
                }
            } else {
                throwJSException(env, ctx);
            }
        }
        JS_FreeAtom(ctx, keys[i].atom);
    }
    js_free(ctx, keys);
    return result;
}

extern "C" JNIEXPORT void JNICALL
Java_com_whl_quickjs_wrapper_QuickJSContext_arrayAdd(JNIEnv *env, jobject thiz, jlong context,
                                                    jlong value, jobject element) {
    auto wrapper = reinterpret_cast<QuickJSWrapper *>(context);
    jint index = wrapper->length(env, value);
    if (index >= 0) wrapper->set(env, thiz, value, element, index);
}
