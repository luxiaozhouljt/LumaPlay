/* LumaPlay additions to OpenWebF QuickJS 2021-03-27. See MIT.txt. */
#include "core/module.c"

/* Preserve the Java wrapper's object dump API using the engine's GC helpers. */
void JS_DumpObjects(JSRuntime *rt)
{
    struct list_head *el;
    printf("JSObjects: {\n");
    JS_DumpObjectHeader(rt);
    list_for_each(el, &rt->gc_obj_list) {
        JS_DumpGCObject(rt, list_entry(el, JSGCObjectHeader, link));
    }
    printf("}\n");
}

/* In this version the module namespace and JSModuleDef fields are private.
 * Use the engine's namespace resolver so re-exports and missing names work. */
JSValue luma_module_namespace(JSContext *ctx, JSModuleDef *module)
{
    return js_get_module_ns(ctx, module);
}

int luma_rename_module(JSContext *ctx, JSModuleDef *module, const char *name)
{
    JSAtom atom = JS_NewAtom(ctx, name);
    if (atom == JS_ATOM_NULL)
        return -1;
    JS_FreeAtom(ctx, module->module_name);
    module->module_name = atom;
    return 0;
}
