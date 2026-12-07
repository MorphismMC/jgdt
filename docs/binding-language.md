# JGDT Binding Language (JBL) — 语言设计与规范

> **当前状态**：**`v0.1` 已落地实现**于 `build-logic`（`BindingsParser`、`BindingsModel`、`emitters/*`、`GenerateBindingsTask`），并应用于全部 7 个原生模块（`modules/*/bindings.jgdt`）。文中标注 **`[v0.2]`–`[v0.4]`** 的部分为面向通用化 Java 原生绑定工具链的演进设计（已结合底层 ABI、JVM/GC 与业界实践完成修订，尚未修改现有 `v0.1` 代码实现）。

---

## 1. 概述、架构定位与前提假设

**JGDT Binding Language（JBL）** 是一门精简的声明式跨边界契约语言（`.jgdt`）。编译器从单一源文件出发，以**零运行时依赖**同时生成四套严格同步的产物：

1. **Plain-C ABI 头文件**（`jgdt_<mod>.h`）—— 无 `<jni.h>` 污染的纯 C/C++ 接口边界。
2. **薄 C11 JNI 转发壳**（`jgdt_<mod>_jni.c`）—— 栈缓冲字符串转码、TOCTOU 安全校验与 ABI 指纹导出。
3. **Java 基线类**（`*Natives.java`，`--release 8`）—— `native` 声明与 `NativeLoader`。
4. **Panama FFM MR-JAR 实现**（`META-INF/versions/25/.../*Natives.java`）—— `MethodHandle` 下调与 `Linker.Option.critical(...)`，零 JNI 开销。

### 明确层级定位：低层传输层 + 共享值类型

JBL 明确锚定在 **Low-Level Transport + Shared Value Definitions**（贴近 OpenJDK `jextract` / LWJGL `*Natives` 定位），而非全自动高层 OO 绑定生成器（如 Mozilla UniFFI）：

- **传输层定位**：生成的 `*Natives` 默认包私有（可配置为 `public`），保持 1:1 映射 C 符号、零装箱、零隐式堆分配。
- **共享值类型不绑架上层 API**：`opaque`、`enum`、`flags`、`struct` 的唯一职责是保证 C 头文件与 Java 之间的常量值、句柄类型和内存布局永不漂移；面向对象封装、`AutoCloseable` 资源托管、`NoOp*` 优雅降级和业务异常体系由库作者在传输层之上自由编写。

### 五条核心原则与目标平台前提

1. **目标平台前提（64 位小端 ABI）**：通用模型限定目标为 **64 位小端 LP64 / LLP64（`x86_64` / `aarch64`）**，禁用任何平台相关位宽整数（如 `usize`），彻底消除 32 位 x86 下 `i64`/`f64` 4 字节对齐分叉与指针字长差异。
2. **Plain-C ABI 为中心**：手写原生代码永远不引入 `<jni.h>`，不接触 `JNIEnv`，可完全脱离 JVM 独立编译与单元测试。
3. **`JNI ≡ FFM` 语义严格对称**：空指针与越界检查、异常行为、RFC-3629 UTF-8 编码（规避 JNI Modified UTF-8 陷阱）、NUL 终止 UTF-16、出参回写顺序以及堆字符串释放时序在双端完全一致。
4. **零运行时依赖**：生成的 Java 代码、`NativeLoader`（内容哈希防锁解压 + `.sha256` 校验 + 属主权限隔离）及 `jgdt_jni.h` 全部自包含。
5. **极简正交文法（LL(1)）**：所有扩展优先走统一的 `@attr(...)` 注解与 `Type<Args>(opts)?` 构造器。

### 明确的非目标

- **不做 C/C++ 头文件解析器**：不像 `jextract` 或 `JavaCPP` 那样解析任意 C/C++ 头文件、宏或模板；JBL 面向“由库作者主动设计一层干净 C ABI”的场景。
- **不做运行时动态 FFI**：不像 JNA / JNR-FFI 在运行期走 `libffi` 或反射；全部下调在编译期静态生成。
- **不做 GC 对象编组**：JVM 堆对象不跨越到 C 侧；跨边界的只有标量、字符串、连续内存切片、POD 结构体与显式回调。

### 生态竞品对比

| 工具 | 输入 | 运行时支持 | 运行时依赖 | 与 JBL 的核心差异 |
| :--- | :--- | :--- | :--- | :--- |
| **OpenJDK `jextract`** | 经 `libclang` 解析 C `.h` | 仅 Java 22+ FFM | 无 | 完整覆盖 C 头文件，但无法兼容 Java 8–21，且暴露偏底层的 `MemorySegment` API |
| **LWJGL Generator** | Kotlin DSL | 仅 Java 8+ JNI | `lwjgl-core` | 图形界性能标杆，但强绑定 LWJGL 运行时且无 Panama FFM MR-JAR 生成 |
| **JavaCPP** | 注解 Java + C++ 头文件 | Java 8+ JNI | `javacpp` 运行时 | 能桥接复杂 C++ 类与模板，但运行时较重且偏 JNI |
| **JNA / JNR-FFI** | Java 接口 | Java 8+（`libffi`） | `jna` / `jnr-ffi` | 免 C 编译，但调用开销高且难以封装 C++ / header-only 宏库 |
| **SWIG / UniFFI / Diplomat** | 自定义 IDL | 多语言 | 视方案而定 | 侧重跨多语言绑定，不解决“同源输出 Java 8 JNI + Java 25 FFM MR-JAR” |
| **JBL (`bindings.jgdt`)** | 极简 `.jgdt` 契约 | **Java 8–24 JNI + Java 22+/25+ FFM** | **零依赖** | 一源双端 MR-JAR 对齐、Plain-C ABI 分层、编译期安全护栏与启动 ABI 指纹校验 |

---

## 2. 词法结构与正式文法

### 注释与文档

- **头部文档注释（`///`）** `[v0.1]`：文件顶部、第一条指令或声明之前连续出现的 `///` 行会收集为 `headerDoc`，生成到 Plain-C 头文件的顶部块注释中。每行 `///` 后的首个空格（若存在）会自动剥离。（声明开始后不允许出现 `///`，且 `headerDoc` 内禁止包含 `*/`。）
- **单行注释（`//`）** `[v0.1]`：在文件任意位置生效。

### 词法记号

```text
IDENT  := [A-Za-z_][A-Za-z0-9_]*
INT    := [0-9]+
STRING := '"' ( [^"\\\r\n] | '\\' ["\\nt] )* '"'
```

### 正式 EBNF 文法

标注 `[v0.1]` 的语法已落地实现；`[v0.2]`–`[v0.4]` 为规划扩展。

```ebnf
file           := directive* import_decl* item+
directive      := ( "class" | "c_prefix" ) IDENT                       (* [v0.1] *)
                | ( "module" | "export_macro" | "prop_prefix" ) IDENT  (* [v0.2] *)
import_decl    := "import" STRING                                      (* [v0.3] 仅可导入纯类型定义 *)

item           := annotation* ( fn_decl                                (* [v0.1] *)
                              | opaque_decl                            (* [v0.2] *)
                              | enum_decl | flags_decl                 (* [v0.2] *)
                              | struct_decl                            (* [v0.3] *)
                              | callback_decl )                        (* [v0.4] *)

annotation     := "@" IDENT ( "(" ann_args? ")" )?                     (* [v0.1] *)
ann_args       := ( STRING | IDENT ) ( "," ( STRING | IDENT ) )* ","?

fn_decl        := "fn" IDENT "(" param_list? ")" ( "->" return_type )? (* [v0.1] *)
param_list     := param ( "," param )* ","?
param          := IDENT ":" type_expr

opaque_decl    := "opaque" IDENT                                       (* [v0.2] *)
enum_decl      := "enum" IDENT ":" int_scalar "{" enumerator+ "}"      (* [v0.2] *)
flags_decl     := "flags" IDENT ":" uint_scalar "{" enumerator+ "}"    (* [v0.2] *)
enumerator     := IDENT "=" int_expr ","?                              (* [v0.2] *)
struct_decl    := "struct" IDENT "{" field_decl+ "}"                   (* [v0.3] *)
field_decl     := IDENT ":" pod_type ","?                              (* [v0.3] *)
callback_decl  := "callback" IDENT "(" param_list? ")" ( "->" return_type )? (* [v0.4] *)

type_expr      := IDENT ( "<" type_args ">" )? ( "(" opt_list ")" )? "?"?
type_args      := type_arg ( "," type_arg )* ","?
type_arg       := IDENT | INT
opt_list       := opt ( "," opt )* ","?
opt            := IDENT ( "=" ( INT | IDENT ) )?

return_type    := IDENT ( "<" IDENT ( "," IDENT )? ">" )? ( "(" return_opts ")" )?
return_opts    := IDENT ( "," IDENT )* ","?
```

### 受限 `import` 规则（`[v0.3]`）

- `import "common.jgdt"` **仅导入共享类型定义**（`opaque`、`enum`、`flags`、`struct`、`callback`），**禁止包含或导入 `fn` 函数声明**，且编译器强制检测并拒绝循环依赖与同名符号冲突。
- 生成的 `<mod>.h` 自动包含或前向声明共享类型的 C 定义，保证多模块项目（如共用 `Status`、基础几何/句柄类型）间定义唯一且互不耦合编译单元。

---

## 3. 类型系统与双端 ABI 映射

### 3.1 标量与强类型句柄（彻底定宽统一）

在 **`v0.2`** 中，**同一类型在函数参数、返回值、切片元素和结构体字段中拥有唯一、固定的 C ABI 表示**，消除 `v0.1` 中参数位子字拓宽与切片/结构体位宽不一致的分裂（同时补齐 `i8`/`u8`/`i16`/`u16` 返回值对称性）。

| JBL 类型 | 状态 | Java 类型 | JNI 类型 | FFM `ValueLayout` | Plain-C ABI（全场景统一） |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `void`（仅返回值） | `[v0.1]` | `void` | `void` | *（void）* | `void` |
| `bool` | `[v0.1]` / `[v0.2]` | `boolean` | `jboolean` | `JAVA_BYTE`（`[v0.2]`） | `uint8_t`（`0` / `1`，`[v0.2]`）<sup>1</sup> |
| `i8` / `u8` | `[v0.2]` / `[v0.1]` | `byte` | `jbyte` | `JAVA_BYTE` | `int8_t` / `uint8_t`<sup>1</sup> |
| `i16` / `u16` | `[v0.1]` / `[v0.2]` | `short` | `jshort` | `JAVA_SHORT` | `int16_t` / `uint16_t`<sup>1</sup> |
| `i32` / `u32` | `[v0.1]` | `int` | `jint` | `JAVA_INT` | `int32_t` / `uint32_t` |
| `i64` / `u64` | `[v0.1]` | `long` | `jlong` | `JAVA_LONG` | `int64_t` / `uint64_t` |
| `handle` | `[v0.1]` | `long` | `jlong` | `JAVA_LONG` | `uint64_t` |
| `ptr` | `[v0.2]` | `long` | `jlong` | `JAVA_LONG`（FFM 侧转 `MemorySegment.ofAddress` 或传 `JAVA_LONG`） | `uintptr_t` / `void *` |
| `f32` / `f64` | `[v0.1]` | `float` / `double` | `jfloat` / `jdouble` | `JAVA_FLOAT` / `JAVA_DOUBLE` | `float` / `double` |
| `opaque Name` | `[v0.2]` | `long`（零装箱） | `jlong` | `JAVA_LONG` | `typedef uint64_t <prefix>Name;` |

> <sup>1</sup> **与 `v0.1` 的演进差异**：现有 `v0.1` 代码生成器将参数位的 `bool`、`u8`、`i16` 拓宽为 C 的 `int32_t`（`ValueLayout.JAVA_INT`），且暂未开放 `u8`/`i16` 返回值。`v0.2` 借助 Panama FFM `Linker` 对 `JAVA_BYTE`/`JAVA_SHORT` 的原生子字 ABI 处理统一收拢为精确位宽，并将 `bool` 固定为 1 字节 `uint8_t`（避开 C/C++ `_Bool` 跨标准与对齐隐患）。**不使用 `usize`**。

**强类型句柄（`opaque Name`）** `[v0.2]`：在 Java 传输层仍保持零装箱 `long`，但在 `.jgdt` 契约与 C 头文件层生成独立 `typedef`，阻止将 `StreamHandle` 误传给需要 `EngineHandle` 的函数。

### 3.2 字符串与所有权生命周期

| JBL 类型 | 方向 | 状态 | Java 类型 | Plain-C ABI | 编组与生命周期说明 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `utf8` / `utf8?` | 入参 | `[v0.1]` | `String` | `const char *` | JNI 栈缓冲（`512` 字节 / `120` UTF-16 码元）；标准 RFC-3629 UTF-8 |
| `utf8(len)` / `utf8(len)?` | 入参 | `[v0.2]` | `String` | `const char *s, int32_t sLen` | 依然保证 NUL 终止，同时传出已知精确字节长：零 `strlen()` 扫描，且对内嵌 `\0` 二进制安全 |
| `utf16` / `utf16?` | 入参 | `[v0.1]` | `String` | `const uint16_t *` | 显式 NUL 终止；JNI 栈缓冲（`264` 码元）；可配 `utf16(len)` 传码元长度 `[v0.2]` |
| `os_path` / `os_path?` | 入参 | `[v0.1]` | `String` | `const jgdt_os_char_t *` | Windows 为 `uint16_t`（UTF-16），POSIX 为 `char`（UTF-8） |
| `borrowed<utf8>` | 返回 | `[v0.1]` | `String` | `const char *` | 原生库拥有生命周期，不释放；`NULL` 映射为 `null` |
| `owned<utf8>(free)` | 返回 | `[v0.1]` | `String` | `char *` | 复制为 Java `String` 后在 `finally`/回写完成后调用 `free(ptr)` |
| `borrowed<utf8>(len)` / `owned<utf8>(free, len)` | 返回 | `[v0.2]` | `String` | 末尾追加 `int64_t *outLen` | 按 C 写回的精确字节长有界读取（`reinterpret(len)`），彻底消除 FFM `Long.MAX_VALUE` 无界扫描与内嵌 `\0` 截断 |

### 3.3 统一内存切片模型（`in` / `out` / `inout` —— 收编 `buffer`）

#### 设计理由：为什么必须保留 Direct `ByteBuffer` 传输能力，但不需要独立的 `buffer` 概念

从 C ABI 第一性原理来看，C 语言里**不存在 Java `ByteBuffer` 这种类型**——C 函数要的永远只是一块连续内存切片（`const T *` 或 `T *` + 可选长度）。把 `buffer` 独立成语言关键词会迫使同一功能写出两份重复的 C 入口和两套绑定（如 `jgdt_tracy.cpp` 中逻辑重复的 `jgdt_tracy_frame_image_buf` 与 `jgdt_tracy_frame_image_bytes`）。

同时，Direct NIO Buffer **传输能力必须保留**：
1. 零依赖 Java 8–21 无法绕过 JNI 正规获取 `ByteBuffer.allocateDirect(...)` 的原生地址；
2. 把 `Buffer` 对象直接穿过绑定调用帧，才能同时靠 JNI 调用帧（Java 8–24）和 `Reference.reachabilityFence`（Java 22+）防止调用期间 GC 释放堆外内存；
3. 大块帧/音频/压缩数据必须零拷贝直传。

因此，自 **`[v0.2]`** 起，取消独立的 `buffer` 概念，统一收编为 **`in` / `out` / `inout` 切片** 的承载选项（`direct` / `any`）。（现有 `v0.1` 保留 `buffer(capacity)` 向后兼容，待 `v0.2` 平滑迁移。）

#### 统一切片与参数选项

支持元素类型：`u8`、`i8` `[v0.2]`、`i16` `[v0.2]`、`u16` `[v0.2]`、`i32`、`u32` `[v0.2]`、`i64` `[v0.2]`、`u64`、`f32`、`f64`。

| 切片形式 | 状态 | Java 签名（默认堆数组） | Java 签名（`direct`） | Plain-C ABI |
| :--- | :--- | :--- | :--- | :--- |
| `in<T>(count)?` | `[v0.1]` | `T[] p` | `Buffer<T> p` | `const T *p, int32_t pCount` |
| `in<T>(stack=N)?` | `[v0.1]` | `T[] p` | *（禁止与 `direct` 同用）* | `const T *p`（JNI 在 `len <= N` 时走栈，**`N * sizeof(T) <= 4096`**） |
| `in<T>(range)?` / `out<T>(range)?` / `inout<T>(range)?` | `[v0.2]` | `T[] p, int pOff, int pLen` | *（`direct` 自带 `[pos, lim)`，无需 `range`）* | `const T *p, int32_t pLen` / `T *p, int32_t pLen` |
| `out<T, N>?` | `[v0.1]` | `T[] p`（长度 `>= N`） | `Buffer<T> p`（`remaining >= N`） | `T *p`（JNI 栈缓冲限制 **`N * sizeof(T) <= 4096`**） |
| `in<T>(len)?` / `out<T>(len)?` / `inout<T>(len)?` | `[v0.2]` | `T[] p` | `Buffer<T> p` | `const T *p, int64_t pLen` / `T *p, int64_t pLen` |
| `in<T>(cap)?` / `out<T>(cap)?` | `[v0.2]` | `T[] p` | `Buffer<T> p`（`[0, capacity)`） | `const T *p, int64_t pCap` / `T *p, int64_t pCap` |

#### Direct 切片与堆区间切片底层安全规范（`[v0.2]`）

1. **`any` 双重载与 `MethodHandle` 分离**：
   - `any` 对同一个 C 符号在 Java 侧生成“全堆数组”与“全 Direct Buffer”**最多 2 个重载**（协同展开，避免组合爆炸）。
   - 在 FFM 下，两个重载**各自绑定独立的 `MethodHandle`**：`array` 重载配合 `@critical_heap` 使用 `Linker.Option.critical(true)`（允许直接访问 Java 堆数组），`direct` 重载使用 `Linker.Option.critical(false)`（无 GC locker 开销）。
2. **消除 TOCTOU 竞态（Single-Snapshot 规则）**：
   - **FFM 侧**：先检查 `isDirect()` / `isReadOnly()` / `ByteOrder.nativeOrder()`，再**只调用一次 `MemorySegment seg = buf.hasRemaining() ? MemorySegment.ofBuffer(buf) : MemorySegment.NULL`**，并直接从 `seg.byteSize()` 计算传给 C 的长度（**禁止**在 `ofBuffer(buf)` 之后再次调 `buf.remaining()`，杜绝并发篡改 `position`/`limit` 导致越界写）。
   - **JNI 侧**：Java 薄包装只读取一次 `pos = buf.position(); lim = buf.limit()` 传给 `private static native`；C JNI 壳子取 `cap = (*env)->GetDirectBufferCapacity(env, buf)` 后二次校验 `pos >= 0 && rem >= 0 && (int64_t)pos + rem <= cap`，确保任意并发修改下都不会发生原生内存越界。
3. **窗口与借用生命周期规则**：
   - `direct` 切片默认使用标准 NIO **`[position, limit)`** 窗口；仅显式写 `raw` / `cap` 时取 `[0, capacity)`；空窗口（`remaining == 0`）双端统一规范化为 `(NULL, 0)`；绑定层永不隐式修改 `buf.position`。
   - **单次调用借用与别名禁止**：所有切片指针仅在本次 C 调用返回前有效，手写 C 不得在函数返回后保留指针（持久化内存应使用 `direct` 结合显式指针/句柄协议）；同时禁止向同一函数调用的两个 `out`/`inout` 参数传入指向重叠区域的同一数组或同一底层内存块。
4. **堆数组 `range` 防溢出边界检查**：
   - 对 `(T[] arr, int off, int len)` 强制校验 `off >= 0 && len >= 0 && off <= arr.length - len`（用减法防 `off + len` 整数溢出），越界直接抛 `IndexOutOfBoundsException`。
5. **显式异常处理（取代静默返回 `0`）**：
   - 非 `?` 参数传 `null` → `NullPointerException`
   - 非 Direct Buffer / 非 `ByteOrder.nativeOrder()` / `out<T, N>` 长度不足 → `IllegalArgumentException`
   - `range` 越界 → `IndexOutOfBoundsException`
   - `out` / `inout` 的 `direct` 切片传入 `buf.isReadOnly()` → `ReadOnlyBufferException`
   - **`@critical` 兼容性**：由于 `direct` 切片指向堆外内存，可直接使用 `@critical`（`critical(false)`）并带 `Reference.reachabilityFence(buf)`。

### 3.4 枚举与位标志（`[v0.2]`）

遵循**零装箱传输层**原则：

- `enum Status : i32 { OK = 0, INVALID_ARG = -1 }`：
  - **Plain-C ABI**：`typedef int32_t <prefix>Status;` + 常量枚举（固定底层整数位宽，消除 C `sizeof(enum)` 平台差异）。
  - **Java**：在 `--release 8` 生成 `public final class Status` 常量类（底层传输签名直接接收/返回基础 `int`/`long`，零装箱）。
- `flags OpenFlags : u32 { NONE = 0, LOW_LATENCY = 1 << 0 }`：
  - **Plain-C ABI**：`typedef uint32_t <prefix>OpenFlags;` + 位标志常量。
  - **Java**：生成基本整型位掩码常量集。

### 3.5 POD 结构体（`[v0.3]`）

`struct Config { ... }` **仅允许 POD 字段**：定宽标量、`opaque`、`enum`、`flags`、定长标量数组（`u32[4]`）及嵌套 POD 结构体。编译期拒绝字符串、切片、`ptr`、回调及自引用。

- **C ABI 一律按指针传递**：`in<S>` → `const <prefix>S *`，`out<S>` / `inout<S>` → `<prefix>S *`。**禁止按值传递或按值返回结构体**，彻底避开 System V / Win64 / AAPCS64 寄存器拆包与 `sret` ABI 差异。
- **编译器布局断言**：生成器按 64 位小端自然对齐计算确定偏移与总大小，并在 `.h` 中生成 C11 断言：
  ```c
  _Static_assert(sizeof(ac_StreamConfig) == 16, "ABI size mismatch");
  _Static_assert(offsetof(ac_StreamConfig, gain) == 12, "ABI offset mismatch");
  ```
- **单结构体 vs 结构体数组分治**：
  - **单个结构体（`in<S>` / `out<S>`）**：生成轻量 Java 值类。FFM 端通过静态 `StructLayout` + `VarHandle` 读写；Java 8 JNI 端由薄包装将标量字段展平传给 `private static native` 并在 C 栈上直接组装为 `S`（**零 `GetFieldID` 反射、零 `byte[]` 堆分配**）。
  - **结构体数组（`in<S>(count, direct)` / `out<S>(count, direct)`）**：**禁止使用 `S[]` 对象数组**（杜绝 O(N) 装箱与逐元素拷贝），强制通过 `direct` `ByteBuffer` 连续内存传递，并由生成器为 `S` 提供 `S.SIZEOF` 与 `S.OFFSET_<FIELD>` 常量。

### 3.6 回调 / Upcall（`[v0.4]`）

回调的工业级建模必须同时解决**外部线程、异常穿透、注销竞态**三大底层生死问题：

1. **统一 C ABI 与安全释放协议**：
   - **`@sync callback LogFn(level: i32, msg: utf8)`**（仅在宿主调用期间触发）：
     - C 签名追加 `void *user_data`；FFM 在 confined `Arena` 创建 `Linker.upcallStub`，JNI 直接透传 `jobject`，零全局引用、零注销竞态。
   - **`callback ErrorFn(code: Status, data: in<u8>(count)?)`**（跨函数返回后持续触发的异步回调）：
     - 宿主函数注册参数在 C ABI 层展开为 **`(cb, void *user_data, void (*destroy_user_data)(void *))`**（采用 GLib `GDestroyNotify` / Rust FFI 成熟协议）。
     - Java 侧**不**允许单方面释放 `Arena.ofShared()` 或 `NewGlobalRef`；C 核心在完成注销并排空所有在途回调线程后，调用 `destroy_user_data(user_data)` 安全释放底层资源，**彻底根治 Unregister-while-Running Use-After-Free**。
2. **外部原生线程安全（Foreign Thread）**：
   - FFM `upcallStub` 由 JDK 自动处理外部线程 attach/detach。
   - JNI 生成的 C 跳板在 `user_data` 中持有 `JavaVM *`：回调触发时若当前原生线程未附加到 JVM，通过 `AttachCurrentThreadAsDaemon` 附加，并绑定 POSIX `pthread_key_create` / Windows `FlsAlloc` 线程退出析构函数自动调用 `DetachCurrentThread`（兼顾音频/驱动高频热路径性能与线程零泄漏）。
3. **禁止 Java 异常穿透 C 栈帧**：
   - Panama FFM 下 upcall 抛出未捕获异常会直接终止整个 JVM 进程；JNI 携带 pending exception 返回 C 帧同样属于未定义行为。
   - 生成的跳板代码强制用 `try { ... } catch (Throwable t) { ... }` 吞断穿透，将异常转交给可配置未捕获异常处理器（默认打印/忽略），并返回类型的安全默认值。

---

## 4. 调用模式、符号推导与运行时安全护栏

### 4.1 调用模式（Call Modes）

| 注解 | 状态 | FFM Linker 选项 | 允许参数 | 允许返回 | 适用场景 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| *（无注解 —— `STANDARD`）* | `[v0.1]` | *（默认）* | 全部 | 全部 | 涉及 I/O、持锁（如 Tracy `-DTRACY_FIBERS`）、大分配或回调的函数 |
| `@critical` | `[v0.1]` | `Linker.Option.critical(false)` | 标量（`[v0.1]`）；+ `opaque`/`enum`/`flags`/`direct` 切片（`[v0.2]`） | 标量 / `opaque` / `enum` / `flags` | 非阻塞叶子函数，不回调 Java 且不访问 JVM 堆 |
| `@critical_heap` | `[v0.1]` | `Linker.Option.critical(true)` | 标量 + 堆数组 `in`/`out`/`inout` 切片 | 标量 / `opaque` / `enum` / `flags` | 非阻塞叶子函数，通过 `MemorySegment.ofArray` 零拷贝读写 Java 原始数组 |

### 4.2 符号推导与常用注解

- **`c_prefix <prefix>` 自动推导** `[v0.1]`：未写 `@c("...")` 时，去掉前导 `native`，按缩写感知规则转 `snake_case`（先 `([A-Z]+)([A-Z][a-z])` 再 `([a-z0-9])([A-Z])`）并拼接 `c_prefix`（如 `nativeSetGLObjectAnnotationString` → `<prefix>set_gl_object_annotation_string`）。
- **`@c("explicit_symbol")`** `[v0.1]`：显式覆盖 C 符号名。
- **`@post_load("sys.prop")`** `[v0.1]`：动态库加载成功后，若 `-D<sys.prop>` 非空则自动调用的单 `String` 参数初始化钩子。
- **`@platform(windows, linux, macos)`** `[v0.2]`：平台限定注解，在非目标 OS 上自动退化为安全空操作。
- **`@deprecated("message")`** `[v0.2]`：为生成的 Java 方法附加 `@Deprecated`。

### 4.3 运行时双端一致性与 ABI 指纹校验（`[v0.2]`）

1. **编译期 ABI 指纹（`abi_hash`）**：
   - 生成器对规范化后的全部函数签名、结构体偏移/大小、枚举底层类型计算一个 64 位确定性哈希，并自动将 `JGDT_EXPORT uint64_t <prefix>abi_hash(void) { return 0x...ULL; }` 输出到**生成的胶水 C 文件**中（**手写 C 核心零改动**）。
   - Java 8 JNI 与 Java 25 FFM 在初始化加载动态库后立即比对一次哈希；若通过 `-D*.jni.path` 加载了错配版本的外部 `.so`/`.dll`，初始化期 0ms 安全拒绝（`ensureLoaded() == false`），杜绝静默栈破坏。
2. **双端异常透传对称**：
   - FFM 下调模板遵循 OpenJDK `jextract` 规范，仅把受检 `Throwable` 包装为 `AssertionError`，对 `Error | RuntimeException`（如 `OutOfMemoryError`）原样透传；
   - 动态库未成功加载时调用本地方法，JNI 与 FFM 统一抛出 `UnsatisfiedLinkError`（消除 `v0.1` 中 FFM 抛出 `IllegalStateException(NullPointerException)` 的行为差异）。

### 4.4 编译期静态校验规则

1. **标识符与唯一性**：校验合法的 Java/C 标识符；至少声明 1 个 `fn`；禁止 Java 方法重名；禁止同一 `cSymbol` 出现冲突原型。
2. **状态码防静默返 `0` 护栏**：
   - 在 `v0.1` 中（非法参数提前返回 `0`），返回 `i32`/`u32` 的函数**禁止**使用非空字符串/切片、`stack=N` 与 `buffer`。
   - 在 `v0.2+` 引入显式异常后，非空参数与 `direct` 切片可安全用于状态码函数；`stack=N` 仍禁止用于状态码返回（避免静默截断）。
3. **C 栈空间上限**：`out<T, N>` 与 `in<T>(stack=N)` 的元素总字节数强制 **`<= 4096` 字节**，超限必须改用变长切片 `out<T>(len)` / `in<T>(len)`，防止 Windows/macOS 线程栈溢出。
4. **CallMode 纯净度**：`@critical` 禁止字符串、回调与堆数组；`@critical_heap` 禁止字符串与回调；`@critical*` 禁止非标量返回。
5. **结构体与导入约束**：`struct` 仅允许 POD 字段且禁止按值传/返；结构体数组仅允许 `direct` 连续内存，禁止 `S[]`；`import` 禁止导入 `fn` 且禁止循环依赖。
6. **文档与钩子约束**：`headerDoc` 仅允许位于文件顶部且不含 `*/`；`@post_load` 最多一次且目标函数仅接一个 `String`。

---

## 5. 完整示例（`[v0.1–v0.4]` 综合预览）

### 输入契约（`audio.jgdt`）

```text
/// Plain-C ABI for an audio DSP engine.
/// Consumed by Java 25+ Panama FFM and the thin C11 JNI shell.

class AudioNatives
c_prefix ac_

import "common_status.jgdt"

opaque EngineHandle

flags OpenFlags : u32 {
    NONE = 0,
    LOW_LATENCY = 1 << 0,
}

struct StreamConfig {
    sampleRate: u32,
    channels: u16,
    flags: OpenFlags,
    gain: f32,
}

@sync
callback LogCallback(level: i32, message: utf8(len))

callback ErrorCallback(code: Status, payload: in<u8>(len)?)

@post_load("ac.native.path")
fn nativeSetLibraryPath(path: os_path)

fn nativeCreate(config: in<StreamConfig>) -> EngineHandle

@critical
fn nativeGetTime(engine: EngineHandle) -> i64

@critical_heap
fn nativeGetVersion(outVer: out<i32, 3>)

// 单一 C 符号同时向 Java 暴露 (byte[], ...) 与 (ByteBuffer, ...) 两个重载
fn nativeSubmitFrame(engine: EngineHandle, pcm: in<u8>(len, any), frames: i32) -> Status

// 池化堆数组区间切片 + direct 浮点输出
fn nativeProcessRange(engine: EngineHandle, src: in<u8>(range), dst: out<f32>(count, direct)) -> Status

fn nativeEnumerate(engine: EngineHandle, onLog: LogCallback?) -> i32
fn nativeSetErrorCallback(engine: EngineHandle, onError: ErrorCallback?) -> Status
fn nativeGetErrorString(code: Status) -> borrowed<utf8>
fn nativeDescribeDevice(engine: EngineHandle, index: i32) -> owned<utf8>(ac_free_string, len)
```

### 生成的 Plain-C ABI 预览（`jgdt_audio.h`）

```c
typedef uint64_t ac_EngineHandle;
typedef uint32_t ac_OpenFlags;

typedef struct ac_StreamConfig {
    uint32_t sampleRate;
    uint16_t channels;
    ac_OpenFlags flags;
    float gain;
} ac_StreamConfig;

_Static_assert(sizeof(ac_StreamConfig) == 16, "ABI size mismatch");
_Static_assert(offsetof(ac_StreamConfig, gain) == 12, "ABI offset mismatch");

typedef void (*ac_LogCallback)(int32_t level, const char *message, int32_t messageLen, void *user_data);
typedef void (*ac_ErrorCallback)(ac_Status code, const uint8_t *payload, int64_t payloadLen, void *user_data);

JGDT_EXPORT uint64_t ac_abi_hash(void); /* 由生成胶水自动实现，手写 C 无需编写 */
JGDT_EXPORT void ac_set_library_path(const jgdt_os_char_t *path);
JGDT_EXPORT ac_EngineHandle ac_create(const ac_StreamConfig *config);
JGDT_EXPORT int64_t ac_get_time(ac_EngineHandle engine);
JGDT_EXPORT void ac_get_version(int32_t *outVer);
JGDT_EXPORT ac_Status ac_submit_frame(ac_EngineHandle engine, const uint8_t *pcm, int64_t pcmLen, int32_t frames);
JGDT_EXPORT ac_Status ac_process_range(ac_EngineHandle engine, const uint8_t *src, int32_t srcLen, float *dst, int32_t dstCount);
JGDT_EXPORT int32_t ac_enumerate(ac_EngineHandle engine, ac_LogCallback onLog, void *onLogUserData);
JGDT_EXPORT ac_Status ac_set_error_callback(
    ac_EngineHandle engine,
    ac_ErrorCallback onError,
    void *onErrorUserData,
    void (*onErrorDestroy)(void *));
JGDT_EXPORT const char *ac_get_error_string(ac_Status code);
JGDT_EXPORT char *ac_describe_device(ac_EngineHandle engine, int32_t index, int64_t *outLen);
JGDT_EXPORT void ac_free_string(char *ptr);
```

---

## 6. 分阶段演进与独立化路线图

| 里程碑 | 能力范围 | 状态 |
| :--- | :--- | :--- |
| **`v0.1`** | 标量（参数拓宽为 `int32_t`）、`utf8`/`utf16`/`os_path`、`borrowed`/`owned`、`in<T>(count, stack=N)?`、定长 `out<T, N>?`、`buffer(capacity)?`、`@critical`、`@critical_heap`、`@post_load`、`@c`、`c_prefix`、Java 8 JNI + Java 25 FFM MR-JAR | **已实现** |
| **`v0.2`** | 定宽统一标量 ABI（含 `uint8_t` bool 与 `i8`/`u8`/`i16`/`u16` 返回）；收编 `buffer` 为 `in`/`out`/`inout`（`direct`/`any`、单快照防 TOCTOU、`range` 区间切片、`<= 4096B` 栈上限、显式异常、`@critical` 兼容 `direct`）；`utf8(len)` 与有界返回串；`opaque`、`enum`/`flags`、`ptr`、`@platform`、`@deprecated`；内置 `abi_hash` 启动校验；FFM 异常透传与未加载对称；参数化前缀与可配 Java 8/11/17 + FFM 22/25 | 规划中 |
| **`v0.3`** | 受限 `import` 纯类型共享；POD `struct`（仅指针传递、C11 `_Static_assert`、单结构体 JNI 字段展平零反射、结构体数组 `direct` + `SIZEOF`/`OFFSET_*`） | 规划中 |
| **`v0.4`** | `@sync` 与持久 `callback`（`AttachCurrentThreadAsDaemon` + TLS 自动 detach、`try/catch` 防穿透、`destroy_user_data` 安全释放协议）；拆分为独立 Gradle 插件与 CLI | 规划中 |

### 独立通用化抽离备忘

当前 [BindingsModel.kt](../build-logic/conventions/src/main/kotlin/net/morphismmc/jgdt/buildlogic/bindings/BindingsModel.kt)、`BindingsParser` 与 `emitters/*` 已完全与 `jgdt` 业务模块解耦。未来若作为通用 Gradle 插件或 CLI 独立发布，只需完成两项收尾：

1. **移除项目硬编码前缀**：将 Emitter、`NativeLoader.java.template` 与 `jgdt_jni.h` 中残留的 `jgdt_*`、`jgdt.jni.path`、`jgdt.cache.dir` 改为插件/契约可配置项。
2. **独立命名与扩展名**：对外发布时建议脱离 `JGDT` 并避开 `JBL` 缩写（与 Harman JBL 音响品牌重名），可选用更直观的独立名称（如 **Panini** `.pni`、**JAbi** `.jabi` 或 **JWire** `.jwire`）。
