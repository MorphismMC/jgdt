package net.morphismmc.jgdt.buildlogic.bindings

import net.morphismmc.jgdt.buildlogic.bindings.emitters.CHeaderEmitter
import net.morphismmc.jgdt.buildlogic.bindings.emitters.Java25FfmEmitter
import net.morphismmc.jgdt.buildlogic.bindings.emitters.Java8Emitter
import net.morphismmc.jgdt.buildlogic.bindings.emitters.JniCEmitter
import net.morphismmc.jgdt.buildlogic.tasks.GenerateBindingsTask
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class BindingsGeneratorTest {

    private fun createTask(): GenerateBindingsTask {
        val project = ProjectBuilder.builder().build()
        return project.tasks.register("generateBindingsTest", GenerateBindingsTask::class.java).get()
    }

    @Test
    fun parsesDocsCommentsPrefixDerivationAndAllParameterTypes() {
        val spec = """
            /// Line one of ABI doc.
            ///
            /// Line two of ABI doc.

            class DemoNatives
            c_prefix jgdt_demo_

            // Regular comment
            @post_load("jgdt.demo.path")
            fn nativeSetPath(path: os_path) // trailing comment

            fn nativeSetGLObjectAnnotationString(glName: u32, key: utf8?) -> i32
            fn nativeLaunchReplayUI(d3d12Device: u64, vec: in<f32>(count, stack=8)?)
            fn nativeDx12Initialize(flags: u32) -> i32
            @critical fn nativeLeaf(a: i16, b: u8, c: bool) -> handle
            @critical_heap fn nativeSpan(out4: out<i32, 4>, flags: i64) -> f64
            @c("custom_submit") fn nativeSubmit(buf: buffer(capacity)?, label: utf16) -> borrowed<utf8>
            fn nativeAllocName(id: f32) -> owned<utf8>(jgdt_demo_free)
        """.trimIndent()

        val model = BindingsParser.parse(spec, "demo.jgdt")
        assertEquals("DemoNatives", model.nativesClass)
        assertEquals("jgdt.demo.path", model.postLoadProperty)
        assertEquals("nativeSetPath", model.postLoadMethod)
        assertEquals("Line one of ABI doc.\n\nLine two of ABI doc.", model.headerDoc)
        assertEquals(8, model.functions.size)

        val byName = model.functions.associateBy { it.name }
        assertEquals("jgdt_demo_set_path", byName.getValue("nativeSetPath").cSymbol)
        assertEquals("jgdt_demo_set_gl_object_annotation_string", byName.getValue("nativeSetGLObjectAnnotationString").cSymbol)
        assertEquals("jgdt_demo_launch_replay_ui", byName.getValue("nativeLaunchReplayUI").cSymbol)
        assertEquals("jgdt_demo_dx12_initialize", byName.getValue("nativeDx12Initialize").cSymbol)
        assertEquals("custom_submit", byName.getValue("nativeSubmit").cSymbol)

        assertEquals(CallMode.CRITICAL, byName.getValue("nativeLeaf").callMode)
        assertEquals(CallMode.CRITICAL_HEAP, byName.getValue("nativeSpan").callMode)
        assertEquals(CallMode.STANDARD, byName.getValue("nativeSubmit").callMode)

        val vecParam = byName.getValue("nativeLaunchReplayUI").params[1].type as InSpan
        assertEquals(ArrayElem.F32, vecParam.elem)
        assertTrue(vecParam.countArg)
        assertTrue(vecParam.nullable)
        assertEquals(8, vecParam.stackMax)

        val outParam = byName.getValue("nativeSpan").params[0].type as OutSpan
        assertEquals(ArrayElem.I32, outParam.elem)
        assertEquals(4, outParam.fixedLen)
        assertFalse(outParam.nullable)

        val bufParam = byName.getValue("nativeSubmit").params[0].type as DirectBufferParam
        assertTrue(bufParam.nullable)
        assertTrue(bufParam.capacityArg)
        assertEquals(BorrowedUtf8, byName.getValue("nativeSubmit").returns)
        assertEquals(OwnedUtf8("jgdt_demo_free"), byName.getValue("nativeAllocName").returns)
    }

    @Test
    fun emitsJniEscapingU8WideningOutSpanNonVoidReturnAndOwnedUtf8Free() {
        val model = BindingsParser.parse(
            """
            class Demo_Natives
            @c("demo_do_work")
            fn native_do_work(b: u8, out2: out<i32, 2>) -> owned<utf8>(demo_free)
            """.trimIndent(),
        )

        val header = CHeaderEmitter.emit("demo", model)
        val java25 = Java25FfmEmitter.emit("net.example.my_pkg", "Demo_Natives", "jgdt_demo", model)
        val jniC = JniCEmitter.emit("net.example.my_pkg", "Demo_Natives", "demo", model)

        assertTrue(header.contains("JGDT_EXPORT char *demo_do_work(int32_t b, int32_t *out2);"))
        assertTrue(header.contains("JGDT_EXPORT void demo_free(char *ptr);"))

        assertTrue(jniC.contains("Java_net_example_my_1pkg_Demo_1Natives_native_1do_1work"))
        assertTrue(jniC.contains("(int32_t)(uint8_t)b"))
        assertTrue(jniC.contains("demo_free(_c_ret);"))

        assertTrue(java25.contains("(b & 0xFF)"))
        assertTrue(java25.contains("MemorySegment.copy(out2_buf, ValueLayout.JAVA_INT, 0L, out2, 0, 2);"))
        // Copy-back must run before returning the converted String.
        val copyIdx = java25.indexOf("MemorySegment.copy(out2_buf")
        val retIdx = java25.indexOf("_ret.reinterpret(Long.MAX_VALUE).getString(0L)")
        assertTrue(copyIdx in 0 until retIdx)
        assertTrue(java25.contains("MH_FREE_DEMO_FREE.invokeExact(_ret);"))
    }

    @Test
    fun emitsCriticalAndCriticalHeapModesCorrectly() {
        val model = BindingsParser.parse(
            """
            class FastNatives
            c_prefix fast_
            @critical fn nativeScalar(x: i32) -> i32
            @critical_heap fn nativeArray(out2: out<u64, 2>)
            """.trimIndent(),
        )
        val java25 = Java25FfmEmitter.emit("net.example", "FastNatives", "jgdt_fast", model)

        assertTrue(java25.contains("downcall(\"fast_scalar\", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT), 1);"))
        assertTrue(java25.contains("downcall(\"fast_array\", FunctionDescriptor.ofVoid(ValueLayout.ADDRESS), 2);"))
        assertTrue(java25.contains("MemorySegment.ofArray(out2)"))
        assertFalse(java25.contains("Arena.ofConfined()"))
    }

    @Test
    fun emitsDirectBufferCapacityArgAndLosslessUtf16Helper() {
        val model = BindingsParser.parse(
            """
            class MediaNatives
            c_prefix media_
            fn nativeSubmit(buf: buffer(capacity), label: utf16, path: os_path)
            """.trimIndent(),
        )
        val header = CHeaderEmitter.emit("media", model)
        val jniC = JniCEmitter.emit("net.example", "MediaNatives", "media", model)
        val java25 = Java25FfmEmitter.emit("net.example", "MediaNatives", "jgdt_media", model)

        assertTrue(header.contains("JGDT_EXPORT void media_submit(const void *buf, int64_t bufCap, const uint16_t *label, const jgdt_os_char_t *path);"))
        assertTrue(jniC.contains("GetDirectBufferCapacity(env, buf)"))
        assertTrue(jniC.contains("(int64_t)buf_cap"))
        assertTrue(java25.contains("FunctionDescriptor.ofVoid(ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.ADDRESS)"))
        assertTrue(java25.contains("(long) buf.capacity()"))
        assertTrue(java25.contains("private static MemorySegment allocateUtf16(Arena arena, String str)"))
        assertTrue(java25.contains("allocateUtf16(arena, label)"))
    }

    @Test
    fun taskGeneratesAllFourSynchronizedArtifactsFromBindingsFile(@TempDir tempDir: File) {
        val jbl = File(tempDir, "bindings.jgdt")
        jbl.writeText(
            """
            /// Sample header doc.
            class SampleNatives
            c_prefix jgdt_sample_

            @post_load("jgdt.sample.path")
            fn nativeInit(path: os_path)
            @critical fn nativePing(id: i32) -> bool
            """.trimIndent(),
        )

        val task = createTask()
        task.bindingsFile.set(jbl)
        task.nativePackage.set("net.morphismmc.jgdt.sample")
        task.libraryName.set("jgdt_sample")
        task.moduleName.set("sample")
        task.javaMainDir.set(File(tempDir, "java8"))
        task.java25Dir.set(File(tempDir, "java25"))
        task.jniCDir.set(File(tempDir, "jni-c"))
        task.cAbiDir.set(File(tempDir, "c-abi"))
        task.generate()

        val java8 = File(tempDir, "java8/net/morphismmc/jgdt/sample/SampleNatives.java").readText()
        val java25 = File(tempDir, "java25/net/morphismmc/jgdt/sample/SampleNatives.java").readText()
        val jniC = File(tempDir, "jni-c/jgdt_sample_jni.c").readText()
        val header = File(tempDir, "c-abi/jgdt_sample.h").readText()

        assertTrue(header.contains("/* Sample header doc. */"))
        assertTrue(header.contains("JGDT_EXPORT void jgdt_sample_init(const jgdt_os_char_t *path);"))
        assertTrue(header.contains("JGDT_EXPORT int32_t jgdt_sample_ping(int32_t id);"))
        assertTrue(java8.contains("private static final boolean LOADED = initLoaded();"))
        assertTrue(java8.contains("System.getProperty(\"jgdt.sample.path\")"))
        assertTrue(java25.contains("private static final boolean FFM_ACTIVE = initFfmActive();"))
        assertTrue(java25.contains("Linker.Option.critical(false)"))
        assertTrue(jniC.contains("#include \"jgdt_sample.h\""))
        assertTrue(jniC.contains("#include \"jgdt_jni.h\""))
        assertNull(BindingsParser.parse("class Minimal\n@c(\"min_ping\") fn ping()").headerDoc)
    }

    @Test
    fun parserAndModelValidationRejectInvalidSpecs() {
        val invalidSpecs = listOf(
            "fn noClass()",
            "class Empty",
            "class Bad\nfn missingPrefix()",
            "class Bad\n@unknown fn f()",
            "class Bad\n@critical @critical_heap fn f()",
            "class Bad\n@critical(1) fn f()",
            "class Bad\n@c(\"a\") fn f(x: unknown_type)",
            "class Bad\n@c(\"a\") fn f(x: in<u8>(bogus))",
            "class Bad\n@c(\"a\") fn f(x: i32?)",
            "class Bad\n@c(\"a\") fn dup()\n@c(\"b\") fn dup()",
            "class Bad\n@c(\"same\") fn a()\n@c(\"same\") fn b(x: i32)",
            "class Bad\n@critical @c(\"a\") fn badCrit(s: utf8)",
            "class Bad\n@critical_heap @c(\"a\") fn badCritHeap(buf: buffer)",
            "class Bad\n@post_load(\"p1\") @c(\"a\") fn f1(s: utf8)\n@post_load(\"p2\") @c(\"b\") fn f2(s: utf8)",
            "class Bad\n@post_load(\"p\") @c(\"a\") fn badHook(x: i32)",
            "class Bad\n@c(\"a\") fn badOut(arr: out<i32, 0>)",
            "class Bad\n@c(\"a\") fn badStack(arr: in<i32>(stack=0))",
            "class Bad\n@c(\"a\") fn badI32NonNullStr(key: utf8) -> i32",
            "class Bad\n@c(\"a\") fn badI32StackMax(vec: in<i32>(stack=4)?) -> i32",
            "class Bad\n@c(\"a\") fn badU32OutSpan(out2: out<i32, 2>) -> u32",
            "/// bad */ comment\nclass Bad\n@c(\"a\") fn ok()",
        )
        for (spec in invalidSpecs) {
            assertThrows(IllegalArgumentException::class.java, { BindingsParser.parse(spec, "bad.jgdt") }, spec)
        }
    }
}
