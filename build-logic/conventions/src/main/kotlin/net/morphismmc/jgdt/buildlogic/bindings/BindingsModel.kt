package net.morphismmc.jgdt.buildlogic.bindings

import java.io.Serializable

/**
 * Declarative single-source-of-truth model for one native binding surface.
 *
 * Parsed from a module's `bindings.jgdt` (JGDT Binding Language / JBL) file by [BindingsParser], then
 * consumed by `GenerateBindingsTask` to emit all four synchronized artifacts:
 *  - Plain-C ABI header `jgdt_<mod>.h`
 *  - Thin JNI forwarding shell `jgdt_<mod>_jni.c`
 *  - Java 8 `*Natives.java`
 *  - Java 25 Panama FFM `*Natives.java`
 */

enum class CallMode {
    /** Standard downcall; allows blocking, I/O, or large arena allocations. */
    STANDARD,

    /** Non-blocking leaf call with scalar arguments only (`Linker.Option.critical(false)`). */
    CRITICAL,

    /** Non-blocking leaf call permitting direct Java heap array access (`Linker.Option.critical(true)`). */
    CRITICAL_HEAP,
}

enum class StringEncoding {
    UTF8,
    UTF16,
    OS_PATH,
}

enum class ArrayElem(
    val javaArrType: String,
    val jniArrType: String,
    val jniElemType: String,
    val cElemType: String,
    val jniRegion: String,
    val ffmElemLayout: String,
    val byteSize: Int,
) {
    U8("byte[]", "jbyteArray", "jbyte", "uint8_t", "Byte", "ValueLayout.JAVA_BYTE", 1),
    I32("int[]", "jintArray", "jint", "int32_t", "Int", "ValueLayout.JAVA_INT", 4),
    F32("float[]", "jfloatArray", "jfloat", "float", "Float", "ValueLayout.JAVA_FLOAT", 4),
    U64("long[]", "jlongArray", "jlong", "uint64_t", "Long", "ValueLayout.JAVA_LONG", 8),
}

sealed interface ParamType : Serializable {
    val javaType: String
    val jniType: String
}

enum class ScalarType(
    override val javaType: String,
    override val jniType: String,
    val cType: String,
    val ffmLayout: String,
) : ParamType {
    HANDLE("long", "jlong", "uint64_t", "ValueLayout.JAVA_LONG"),
    BOOL("boolean", "jboolean", "int32_t", "ValueLayout.JAVA_INT"),
    U8("byte", "jbyte", "int32_t", "ValueLayout.JAVA_INT"),
    I16("short", "jshort", "int32_t", "ValueLayout.JAVA_INT"),
    I32("int", "jint", "int32_t", "ValueLayout.JAVA_INT"),
    U32("int", "jint", "uint32_t", "ValueLayout.JAVA_INT"),
    I64("long", "jlong", "int64_t", "ValueLayout.JAVA_LONG"),
    U64("long", "jlong", "uint64_t", "ValueLayout.JAVA_LONG"),
    F32("float", "jfloat", "float", "ValueLayout.JAVA_FLOAT"),
    F64("double", "jdouble", "double", "ValueLayout.JAVA_DOUBLE"),
}

data class StringParam(
    val encoding: StringEncoding,
    val nullable: Boolean = false,
) : ParamType {
    override val javaType: String get() = "String"
    override val jniType: String get() = "jstring"

    val cType: String
        get() = when (encoding) {
            StringEncoding.UTF8 -> "const char *"
            StringEncoding.UTF16 -> "const uint16_t *"
            StringEncoding.OS_PATH -> "const jgdt_os_char_t *"
        }
}

data class InSpan(
    val elem: ArrayElem,
    val countArg: Boolean = false,
    val nullable: Boolean = false,
    val stackMax: Int? = null,
) : ParamType {
    override val javaType: String get() = elem.javaArrType
    override val jniType: String get() = elem.jniArrType
}

data class OutSpan(
    val elem: ArrayElem,
    val fixedLen: Int,
    val nullable: Boolean = false,
) : ParamType {
    override val javaType: String get() = elem.javaArrType
    override val jniType: String get() = elem.jniArrType
}

data class DirectBufferParam(
    val nullable: Boolean = false,
    val capacityArg: Boolean = false,
) : ParamType {
    override val javaType: String get() = "ByteBuffer"
    override val jniType: String get() = "jobject"
}

sealed interface ReturnType : Serializable {
    val javaType: String
    val jniType: String
    val cType: String
    val ffmLayout: String
    val javaDefault: String
    val jniDefault: String
}

enum class ScalarReturn(
    override val javaType: String,
    override val jniType: String,
    override val cType: String,
    override val ffmLayout: String,
    override val javaDefault: String,
    override val jniDefault: String,
) : ReturnType {
    VOID("void", "void", "void", "", "", ""),
    BOOL("boolean", "jboolean", "int32_t", "ValueLayout.JAVA_INT", "false", "JNI_FALSE"),
    I32("int", "jint", "int32_t", "ValueLayout.JAVA_INT", "0", "0"),
    U32("int", "jint", "uint32_t", "ValueLayout.JAVA_INT", "0", "0"),
    I64("long", "jlong", "int64_t", "ValueLayout.JAVA_LONG", "0L", "0"),
    U64("long", "jlong", "uint64_t", "ValueLayout.JAVA_LONG", "0L", "0"),
    HANDLE("long", "jlong", "uint64_t", "ValueLayout.JAVA_LONG", "0L", "0"),
    F32("float", "jfloat", "float", "ValueLayout.JAVA_FLOAT", "0.0f", "0.0f"),
    F64("double", "jdouble", "double", "ValueLayout.JAVA_DOUBLE", "0.0", "0.0"),
}

/** C string pointer whose lifetime is owned by the native library (never freed by caller). */
data object BorrowedUtf8 : ReturnType {
    override val javaType: String get() = "String"
    override val jniType: String get() = "jstring"
    override val cType: String get() = "const char *"
    override val ffmLayout: String get() = "ValueLayout.ADDRESS"
    override val javaDefault: String get() = "null"
    override val jniDefault: String get() = "NULL"
}

/** Heap-allocated C string pointer freed immediately after copying into a Java String. */
data class OwnedUtf8(val freeSymbol: String) : ReturnType {
    override val javaType: String get() = "String"
    override val jniType: String get() = "jstring"
    override val cType: String get() = "char *"
    override val ffmLayout: String get() = "ValueLayout.ADDRESS"
    override val javaDefault: String get() = "null"
    override val jniDefault: String get() = "NULL"
}

data class BindingParamModel(
    val name: String,
    val type: ParamType,
) : Serializable

data class BindingFnModel(
    val name: String,
    val cSymbol: String,
    val returns: ReturnType,
    val callMode: CallMode,
    val params: List<BindingParamModel>,
) : Serializable

data class BindingsModel(
    val nativesClass: String,
    val postLoadProperty: String?,
    val postLoadMethod: String?,
    val functions: List<BindingFnModel>,
    val headerDoc: String? = null,
) : Serializable {

    fun validate(): BindingsModel {
        require(IDENT_REGEX.matches(nativesClass)) {
            "Invalid nativesClass identifier '$nativesClass'"
        }
        require(functions.isNotEmpty()) {
            "Bindings spec '$nativesClass' must declare at least one function"
        }
        require(postLoadProperty == null || postLoadMethod != null) {
            "Bindings spec '$nativesClass': postLoadMethod is required when postLoadProperty is set"
        }
        require(postLoadProperty == null || postLoadProperty.isNotBlank()) {
            "Bindings spec '$nativesClass': postLoadProperty must not be blank"
        }

        val seenFnNames = HashSet<String>()
        val seenCSymbols = HashMap<String, List<String>>()
        for (fn in functions) {
            validateFunction(fn)
            require(seenFnNames.add(fn.name)) {
                "Bindings spec '$nativesClass': duplicate function name '${fn.name}'"
            }
            val sig = cSignatureKey(fn)
            val prev = seenCSymbols.putIfAbsent(fn.cSymbol, sig)
            require(prev == null || prev == sig) {
                "Bindings spec '$nativesClass': conflicting C prototypes for symbol '${fn.cSymbol}'"
            }
        }

        if (postLoadProperty != null) {
            val hookFn = functions.find { it.name == postLoadMethod }
            require(hookFn != null) {
                "Bindings spec '$nativesClass': postLoadMethod '$postLoadMethod' is not declared"
            }
            require(hookFn.params.size == 1 && hookFn.params[0].type is StringParam) {
                "Bindings spec '$nativesClass': postLoadMethod '$postLoadMethod' must take exactly one String parameter"
            }
        }

        val normalizedDoc = headerDoc?.trim()?.takeIf { it.isNotEmpty() }
        require(normalizedDoc == null || !normalizedDoc.contains("*/")) {
            "Bindings spec '$nativesClass': headerDoc must not contain '*/'"
        }

        return if (normalizedDoc == headerDoc) this else copy(headerDoc = normalizedDoc)
    }

    private fun validateFunction(fn: BindingFnModel) {
        require(IDENT_REGEX.matches(fn.name)) {
            "Invalid Java method identifier '${fn.name}'"
        }
        require(IDENT_REGEX.matches(fn.cSymbol)) {
            "Invalid C symbol identifier '${fn.cSymbol}' on fn '${fn.name}'"
        }
        val ret = fn.returns
        if (ret is OwnedUtf8) {
            require(IDENT_REGEX.matches(ret.freeSymbol)) {
                "Invalid freeSymbol identifier '${ret.freeSymbol}' on fn '${fn.name}'"
            }
        }
        val seenParams = HashSet<String>()
        for (p in fn.params) {
            require(IDENT_REGEX.matches(p.name)) {
                "Invalid parameter identifier '${p.name}' on fn '${fn.name}'"
            }
            require(seenParams.add(p.name)) {
                "Duplicate parameter name '${p.name}' on fn '${fn.name}'"
            }
            when (val t = p.type) {
                is InSpan -> require(t.stackMax == null || t.stackMax > 0) {
                    "InSpan parameter '${p.name}' on fn '${fn.name}' requires stackMax > 0"
                }
                is OutSpan -> require(t.fixedLen > 0) {
                    "OutSpan parameter '${p.name}' on fn '${fn.name}' requires fixedLen > 0"
                }
                else -> Unit
            }
        }
        if (ret == ScalarReturn.I32 || ret == ScalarReturn.U32) {
            for (p in fn.params) {
                val hasSilentZeroGuard = when (val t = p.type) {
                    is StringParam -> !t.nullable
                    is InSpan -> !t.nullable || t.stackMax != null
                    is OutSpan -> !t.nullable
                    is DirectBufferParam -> true
                    is ScalarType -> false
                }
                require(!hasSilentZeroGuard) {
                    "fn '${fn.name}' returns $ret where default 0 can mean success (e.g. HRESULT/status); " +
                        "parameter '${p.name}' must be nullable without a pre-call default-0 guard " +
                        "so the C layer can return an explicit error code"
                }
            }
        }
        when (fn.callMode) {
            CallMode.STANDARD -> Unit
            CallMode.CRITICAL -> {
                require(ret is ScalarReturn) {
                    "fn '${fn.name}' with CallMode.CRITICAL must return a ScalarReturn"
                }
                require(fn.params.all { it.type is ScalarType }) {
                    "fn '${fn.name}' with CallMode.CRITICAL may only use ScalarType parameters"
                }
            }
            CallMode.CRITICAL_HEAP -> {
                require(ret is ScalarReturn) {
                    "fn '${fn.name}' with CallMode.CRITICAL_HEAP must return a ScalarReturn"
                }
                require(fn.params.all { it.type is ScalarType || it.type is InSpan || it.type is OutSpan }) {
                    "fn '${fn.name}' with CallMode.CRITICAL_HEAP may only use ScalarType, InSpan, or OutSpan parameters"
                }
            }
        }
    }

    private fun cSignatureKey(fn: BindingFnModel): List<String> = buildList {
        add(fn.returns.cType)
        for (p in fn.params) {
            when (val t = p.type) {
                is ScalarType -> add(t.cType)
                is StringParam -> add(t.cType)
                is InSpan -> {
                    add("const ${t.elem.cElemType} *")
                    if (t.countArg) add("int32_t")
                }
                is OutSpan -> add("${t.elem.cElemType} *")
                is DirectBufferParam -> {
                    add("const void *")
                    if (t.capacityArg) add("int64_t")
                }
            }
        }
    }

    companion object {
        internal val IDENT_REGEX = Regex("^[A-Za-z_][A-Za-z0-9_]*$")
    }
}
