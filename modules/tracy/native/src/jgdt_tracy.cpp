#include <cstdint>
#include <cstring>
#include <memory>
#include <mutex>
#include <string>
#include <unordered_set>
#include <vector>

#include "tracy/TracyC.h"
#include "jgdt_tracy.h"

namespace jgdt_tracy_internal {
uint64_t connection_id() noexcept;
} // namespace jgdt_tracy_internal

namespace {

// Leaked-on-purpose singletons: Tracy's profiler flush thread may still read
// interned strings / source locations while the process unwinds, so these must
// never be destructed (avoids static destruction-order fiasco).
std::mutex& g_intern_mutex = *new std::mutex;
std::unordered_set<std::string>& g_interned_strings = *new std::unordered_set<std::string>;

// Tracy stores text lengths in uint16_t fields and asserts when the size does
// not fit; clamp strings so oversized input truncates instead of aborting.
constexpr size_t kTracyMaxTextLen = 65534;

inline size_t cstr_len(const char* str) {
    const size_t n = std::strlen(str);
    return n > kTracyMaxTextLen ? kTracyMaxTextLen : n;
}

const char* intern_cstr(const char* str) {
    if (str == nullptr) {
        return nullptr;
    }
    std::lock_guard<std::mutex> lock(g_intern_mutex);
    auto result = g_interned_strings.emplace(str);
    return result.first->c_str();
}

const char* as_interned_ptr(uint64_t namePtr) {
    if (namePtr == 0) {
        return nullptr;
    }
    return reinterpret_cast<const char*>(static_cast<uintptr_t>(namePtr));
}

struct OwnedSourceLocation {
    std::string name;
    std::string function;
    std::string file;
    ___tracy_source_location_data data;
};

std::mutex& g_srcloc_mutex = *new std::mutex;
std::vector<std::unique_ptr<OwnedSourceLocation>>& g_srclocs =
    *new std::vector<std::unique_ptr<OwnedSourceLocation>>;

const ___tracy_source_location_data* as_srcloc(uint64_t ptr) {
    if (ptr == 0) {
        return nullptr;
    }
    return reinterpret_cast<const ___tracy_source_location_data*>(static_cast<uintptr_t>(ptr));
}

TracyCZoneCtx make_zone_ctx(int32_t id, int32_t active, uint64_t connectionId) {
    TracyCZoneCtx ctx{};
    ctx.id = static_cast<uint32_t>(id);
    ctx.active = active != 0 ? 1 : 0;
#ifdef TRACY_ON_DEMAND
    ctx.connectionId = static_cast<uint64_t>(connectionId);
#else
    (void)connectionId;
#endif
    return ctx;
}

inline bool matches_connection(uint64_t expectedConnectionId) {
    return expectedConnectionId != 0ULL
        && jgdt_tracy_internal::connection_id() == expectedConnectionId;
}

} // namespace

extern "C" {

JGDT_EXPORT uint64_t jgdt_tracy_zone_begin_raw(uint64_t srcLocPtr) {
    const ___tracy_source_location_data* srcloc =
        reinterpret_cast<const ___tracy_source_location_data*>(static_cast<uintptr_t>(srcLocPtr));
    if (srcloc == nullptr) {
        return 0ULL;
    }
    TracyCZoneCtx ctx = ___tracy_emit_zone_begin(srcloc, 1);
    if (ctx.active == 0) {
        return 0ULL;
    }
#ifdef TRACY_ON_DEMAND
    uint64_t conn = ctx.connectionId;
#else
    uint64_t conn = 0ULL;
#endif
    return (static_cast<uint64_t>(ctx.id) << 32) | ((conn & 0x7FFFFFFFULL) | 0x80000000ULL);
}

JGDT_EXPORT void jgdt_tracy_zone_end_raw(uint64_t token) {
    if (token == 0ULL) {
        return;
    }
    TracyCZoneCtx ctx{};
    ctx.id = static_cast<uint32_t>(token >> 32);
    ctx.active = 1;
#ifdef TRACY_ON_DEMAND
    ctx.connectionId = token & 0x7FFFFFFFULL;
#endif
    ___tracy_emit_zone_end(ctx);
}

JGDT_EXPORT void jgdt_tracy_plot_double_ptr(uint64_t namePtr, double value) {
    const char* name = reinterpret_cast<const char*>(static_cast<uintptr_t>(namePtr));
    if (name != nullptr) {
        ___tracy_emit_plot(name, value);
    }
}

JGDT_EXPORT void jgdt_tracy_plot_float_ptr(uint64_t namePtr, float value) {
    const char* name = reinterpret_cast<const char*>(static_cast<uintptr_t>(namePtr));
    if (name != nullptr) {
        ___tracy_emit_plot_float(name, value);
    }
}

JGDT_EXPORT void jgdt_tracy_plot_long_ptr(uint64_t namePtr, int64_t value) {
    const char* name = reinterpret_cast<const char*>(static_cast<uintptr_t>(namePtr));
    if (name != nullptr) {
        ___tracy_emit_plot_int(name, value);
    }
}

JGDT_EXPORT void jgdt_tracy_memory_alloc_named_ptr(uint64_t ptr, uint64_t size, uint64_t namePtr) {
    const char* name = reinterpret_cast<const char*>(static_cast<uintptr_t>(namePtr));
    if (ptr != 0ULL && static_cast<int64_t>(size) >= 0 && name != nullptr) {
        ___tracy_emit_memory_alloc_named(
            reinterpret_cast<const void*>(static_cast<uintptr_t>(ptr)),
            static_cast<size_t>(size),
            name
        );
    }
}

JGDT_EXPORT void jgdt_tracy_memory_free_named_ptr(uint64_t ptr, uint64_t namePtr) {
    const char* name = reinterpret_cast<const char*>(static_cast<uintptr_t>(namePtr));
    if (ptr != 0ULL && name != nullptr) {
        ___tracy_emit_memory_free_named(
            reinterpret_cast<const void*>(static_cast<uintptr_t>(ptr)),
            name
        );
    }
}

JGDT_EXPORT void jgdt_tracy_frame_mark_ptr(uint64_t namePtr) {
    const char* name = reinterpret_cast<const char*>(static_cast<uintptr_t>(namePtr));
    ___tracy_emit_frame_mark(name);
}

JGDT_EXPORT int32_t jgdt_tracy_is_connected(void) {
    return ___tracy_connected();
}

JGDT_EXPORT uint64_t jgdt_tracy_connection_id(void) {
    return jgdt_tracy_internal::connection_id();
}

JGDT_EXPORT int64_t jgdt_tracy_get_time(void) {
    return ___tracy_get_time();
}

JGDT_EXPORT uint64_t jgdt_tracy_intern_string_utf8(const char* value) {
    if (value == nullptr) {
        return 0ULL;
    }
    return static_cast<uint64_t>(reinterpret_cast<uintptr_t>(intern_cstr(value)));
}

JGDT_EXPORT uint64_t jgdt_tracy_alloc_source_location_utf8(
    const char* name, const char* function, const char* file, int32_t line, int32_t color) {
    auto owned = std::make_unique<OwnedSourceLocation>();
    if (name != nullptr) {
        owned->name = name;
    }
    if (function != nullptr) {
        owned->function = function;
    }
    if (file != nullptr) {
        owned->file = file;
    }
    owned->data.name = owned->name.empty() ? nullptr : owned->name.c_str();
    owned->data.function = owned->function.c_str();
    owned->data.file = owned->file.c_str();
    owned->data.line = static_cast<uint32_t>(line);
    owned->data.color = static_cast<uint32_t>(color);

    const ___tracy_source_location_data* ptr = &owned->data;
    {
        std::lock_guard<std::mutex> lock(g_srcloc_mutex);
        g_srclocs.push_back(std::move(owned));
    }
    return static_cast<uint64_t>(reinterpret_cast<uintptr_t>(ptr));
}

JGDT_EXPORT void jgdt_tracy_zone_begin(uint64_t srcLocPtr, int32_t active, uint64_t* outCtx2) {
    if (outCtx2 == nullptr) {
        return;
    }
    const ___tracy_source_location_data* srcloc =
        reinterpret_cast<const ___tracy_source_location_data*>(static_cast<uintptr_t>(srcLocPtr));
    if (srcloc == nullptr) {
        outCtx2[0] = 0ULL;
        outCtx2[1] = 0ULL;
        return;
    }
    TracyCZoneCtx ctx = ___tracy_emit_zone_begin(srcloc, active != 0 ? 1 : 0);
    outCtx2[0] = (static_cast<uint64_t>(ctx.id) << 32) | (ctx.active != 0 ? 1ULL : 0ULL);
#ifdef TRACY_ON_DEMAND
    outCtx2[1] = ctx.connectionId;
#else
    outCtx2[1] = 0ULL;
#endif
}

JGDT_EXPORT void jgdt_tracy_zone_end(int32_t id, int32_t active, uint64_t connectionId) {
    ___tracy_emit_zone_end(make_zone_ctx(id, active, connectionId));
}

JGDT_EXPORT void jgdt_tracy_zone_text(int32_t id, int32_t active, uint64_t connectionId, const char* text) {
    if (text == nullptr) {
        return;
    }
    ___tracy_emit_zone_text(
        make_zone_ctx(id, active, connectionId), text, cstr_len(text));
}

JGDT_EXPORT void jgdt_tracy_zone_name(int32_t id, int32_t active, uint64_t connectionId, const char* name) {
    if (name == nullptr) {
        return;
    }
    ___tracy_emit_zone_name(
        make_zone_ctx(id, active, connectionId), name, cstr_len(name));
}

JGDT_EXPORT void jgdt_tracy_zone_color(int32_t id, int32_t active, uint64_t connectionId, int32_t color) {
    ___tracy_emit_zone_color(
        make_zone_ctx(id, active, connectionId), static_cast<uint32_t>(color));
}

JGDT_EXPORT void jgdt_tracy_zone_value(int32_t id, int32_t active, uint64_t connectionId, uint64_t value) {
    ___tracy_emit_zone_value(make_zone_ctx(id, active, connectionId), value);
}

JGDT_EXPORT void jgdt_tracy_frame_mark_utf8(const char* name) {
    ___tracy_emit_frame_mark(intern_cstr(name));
}

JGDT_EXPORT void jgdt_tracy_frame_mark_start_utf8(const char* name) {
    if (name == nullptr) {
        return;
    }
    ___tracy_emit_frame_mark_start(intern_cstr(name));
}

JGDT_EXPORT void jgdt_tracy_frame_mark_end_utf8(const char* name) {
    if (name == nullptr) {
        return;
    }
    ___tracy_emit_frame_mark_end(intern_cstr(name));
}

JGDT_EXPORT void jgdt_tracy_frame_mark_start_ptr(uint64_t namePtr) {
    const char* name = as_interned_ptr(namePtr);
    if (name != nullptr) {
        ___tracy_emit_frame_mark_start(name);
    }
}

JGDT_EXPORT void jgdt_tracy_frame_mark_end_ptr(uint64_t namePtr) {
    const char* name = as_interned_ptr(namePtr);
    if (name != nullptr) {
        ___tracy_emit_frame_mark_end(name);
    }
}

static bool valid_frame_image_dims(int32_t width, int32_t height, int32_t offset) {
    return width > 0 && height > 0
        && width <= 65535 && height <= 65535
        && (width & 3) == 0 && (height & 3) == 0
        && offset >= 0 && offset <= 255;
}

JGDT_EXPORT void jgdt_tracy_frame_image_ptr(
    uint64_t ptr, int32_t width, int32_t height, int32_t offset, int32_t flip) {
    if (ptr == 0ULL || !valid_frame_image_dims(width, height, offset)) {
        return;
    }
    ___tracy_emit_frame_image(
        reinterpret_cast<const void*>(static_cast<uintptr_t>(ptr)),
        static_cast<uint16_t>(width),
        static_cast<uint16_t>(height),
        static_cast<uint8_t>(offset),
        flip != 0 ? 1 : 0
    );
}

JGDT_EXPORT void jgdt_tracy_frame_image_buf(
    const void* directBuf, int64_t directBufCap, int32_t width, int32_t height, int32_t offset, int32_t flip) {
    if (directBuf == nullptr || !valid_frame_image_dims(width, height, offset)) {
        return;
    }
    if (directBufCap < static_cast<int64_t>(width) * static_cast<int64_t>(height) * 4LL) {
        return;
    }
    jgdt_tracy_frame_image_ptr(
        static_cast<uint64_t>(reinterpret_cast<uintptr_t>(directBuf)),
        width,
        height,
        offset,
        flip
    );
}

JGDT_EXPORT void jgdt_tracy_frame_image_bytes(
    const uint8_t* rgbaBytes, int32_t rgbaBytesCount, int32_t width, int32_t height, int32_t offset, int32_t flip) {
    if (rgbaBytes == nullptr || !valid_frame_image_dims(width, height, offset)) {
        return;
    }
    if (static_cast<int64_t>(rgbaBytesCount) < static_cast<int64_t>(width) * static_cast<int64_t>(height) * 4LL) {
        return;
    }
    jgdt_tracy_frame_image_ptr(
        static_cast<uint64_t>(reinterpret_cast<uintptr_t>(rgbaBytes)),
        width,
        height,
        offset,
        flip
    );
}

JGDT_EXPORT void jgdt_tracy_plot_double_utf8(const char* name, double value) {
    if (name == nullptr) {
        return;
    }
    ___tracy_emit_plot(intern_cstr(name), value);
}

JGDT_EXPORT void jgdt_tracy_plot_float_utf8(const char* name, float value) {
    if (name == nullptr) {
        return;
    }
    ___tracy_emit_plot_float(intern_cstr(name), value);
}

JGDT_EXPORT void jgdt_tracy_plot_long_utf8(const char* name, int64_t value) {
    if (name == nullptr) {
        return;
    }
    ___tracy_emit_plot_int(intern_cstr(name), value);
}

JGDT_EXPORT void jgdt_tracy_plot_config_utf8(
    const char* name, int32_t format, int32_t step, int32_t fill, int32_t color) {
    if (name == nullptr) {
        return;
    }
    ___tracy_emit_plot_config(
        intern_cstr(name), format, step != 0 ? 1 : 0, fill != 0 ? 1 : 0, static_cast<uint32_t>(color));
}

JGDT_EXPORT void jgdt_tracy_plot_config_ptr(
    uint64_t namePtr, int32_t format, int32_t step, int32_t fill, int32_t color) {
    const char* name = as_interned_ptr(namePtr);
    if (name != nullptr) {
        ___tracy_emit_plot_config(
            name, format, step != 0 ? 1 : 0, fill != 0 ? 1 : 0, static_cast<uint32_t>(color));
    }
}

JGDT_EXPORT void jgdt_tracy_message_utf8(const char* text, int32_t color) {
    if (text == nullptr) {
        return;
    }
    ___tracy_emit_logString(TracyMessageSeverityInfo, color, 0, cstr_len(text), text);
}

JGDT_EXPORT void jgdt_tracy_message_severity_utf8(int32_t severity, const char* text, int32_t color) {
    if (text == nullptr) {
        return;
    }
    ___tracy_emit_logString(static_cast<int8_t>(severity), color, 0, cstr_len(text), text);
}

JGDT_EXPORT void jgdt_tracy_app_info_utf8(const char* text) {
    if (text == nullptr) {
        return;
    }
    ___tracy_emit_message_appinfo(text, cstr_len(text));
}

JGDT_EXPORT void jgdt_tracy_set_thread_name_utf8(const char* name) {
    if (name == nullptr) {
        return;
    }
    ___tracy_set_thread_name(name);
}

JGDT_EXPORT void jgdt_tracy_fiber_enter_utf8(const char* name) {
    if (name == nullptr) {
        return;
    }
    ___tracy_fiber_enter(intern_cstr(name));
}

JGDT_EXPORT void jgdt_tracy_fiber_leave(void) {
    ___tracy_fiber_leave();
}

JGDT_EXPORT void jgdt_tracy_memory_alloc(uint64_t ptr, int64_t size) {
    if (ptr != 0ULL && size >= 0) {
        ___tracy_emit_memory_alloc(
            reinterpret_cast<const void*>(static_cast<uintptr_t>(ptr)), static_cast<size_t>(size));
    }
}

JGDT_EXPORT void jgdt_tracy_memory_free(uint64_t ptr) {
    if (ptr != 0ULL) {
        ___tracy_emit_memory_free(reinterpret_cast<const void*>(static_cast<uintptr_t>(ptr)));
    }
}

JGDT_EXPORT void jgdt_tracy_memory_alloc_named_utf8(uint64_t ptr, int64_t size, const char* name) {
    if (ptr == 0ULL || size < 0 || name == nullptr) {
        return;
    }
    ___tracy_emit_memory_alloc_named(
        reinterpret_cast<const void*>(static_cast<uintptr_t>(ptr)),
        static_cast<size_t>(size),
        intern_cstr(name)
    );
}

JGDT_EXPORT void jgdt_tracy_memory_free_named_utf8(uint64_t ptr, const char* name) {
    if (ptr == 0ULL || name == nullptr) {
        return;
    }
    ___tracy_emit_memory_free_named(
        reinterpret_cast<const void*>(static_cast<uintptr_t>(ptr)), intern_cstr(name));
}

JGDT_EXPORT void jgdt_tracy_memory_discard_utf8(const char* name) {
    if (name == nullptr) {
        return;
    }
    ___tracy_emit_memory_discard(intern_cstr(name));
}

JGDT_EXPORT void jgdt_tracy_memory_discard_ptr(uint64_t namePtr) {
    const char* name = as_interned_ptr(namePtr);
    if (name != nullptr) {
        ___tracy_emit_memory_discard(name);
    }
}

JGDT_EXPORT uint64_t jgdt_tracy_lock_announce(uint64_t srcLocPtr) {
    const ___tracy_source_location_data* srcloc = as_srcloc(srcLocPtr);
    if (srcloc == nullptr) {
        return 0ULL;
    }
    return static_cast<uint64_t>(reinterpret_cast<uintptr_t>(___tracy_announce_lockable_ctx(srcloc)));
}

JGDT_EXPORT void jgdt_tracy_lock_terminate(uint64_t lockPtr) {
    if (lockPtr != 0ULL) {
        ___tracy_terminate_lockable_ctx(
            reinterpret_cast<TracyCLockCtx>(static_cast<uintptr_t>(lockPtr)));
    }
}

JGDT_EXPORT int32_t jgdt_tracy_lock_before_lock(uint64_t lockPtr) {
    if (lockPtr == 0ULL) {
        return 0;
    }
    return ___tracy_before_lock_lockable_ctx(
        reinterpret_cast<TracyCLockCtx>(static_cast<uintptr_t>(lockPtr))) != 0 ? 1 : 0;
}

JGDT_EXPORT void jgdt_tracy_lock_after_lock(uint64_t lockPtr) {
    if (lockPtr != 0ULL) {
        ___tracy_after_lock_lockable_ctx(reinterpret_cast<TracyCLockCtx>(static_cast<uintptr_t>(lockPtr)));
    }
}

JGDT_EXPORT void jgdt_tracy_lock_before_unlock(uint64_t lockPtr) {
    if (lockPtr != 0ULL) {
        ___tracy_before_unlock_lockable_ctx(
            reinterpret_cast<TracyCLockCtx>(static_cast<uintptr_t>(lockPtr)));
    }
}

JGDT_EXPORT void jgdt_tracy_lock_after_try_lock(uint64_t lockPtr, int32_t acquired) {
    if (lockPtr != 0ULL) {
        ___tracy_after_try_lock_lockable_ctx(
            reinterpret_cast<TracyCLockCtx>(static_cast<uintptr_t>(lockPtr)), acquired != 0 ? 1 : 0);
    }
}

JGDT_EXPORT void jgdt_tracy_lock_custom_name(uint64_t lockPtr, const char* name) {
    if (lockPtr == 0ULL || name == nullptr) {
        return;
    }
    ___tracy_custom_name_lockable_ctx(
        reinterpret_cast<TracyCLockCtx>(static_cast<uintptr_t>(lockPtr)), name, cstr_len(name));
}

JGDT_EXPORT uint64_t jgdt_tracy_shared_lock_announce(uint64_t srcLocPtr) {
    const ___tracy_source_location_data* srcloc = as_srcloc(srcLocPtr);
    if (srcloc == nullptr) {
        return 0ULL;
    }
    return static_cast<uint64_t>(reinterpret_cast<uintptr_t>(___tracy_announce_shared_lockable_ctx(srcloc)));
}

JGDT_EXPORT void jgdt_tracy_shared_lock_terminate(uint64_t lockPtr) {
    if (lockPtr != 0ULL) {
        ___tracy_terminate_shared_lockable_ctx(
            reinterpret_cast<TracyCSharedLockCtx>(static_cast<uintptr_t>(lockPtr)));
    }
}

JGDT_EXPORT int32_t jgdt_tracy_shared_lock_before_lock(uint64_t lockPtr) {
    if (lockPtr == 0ULL) {
        return 0;
    }
    return ___tracy_before_lock_shared_lockable_ctx(
        reinterpret_cast<TracyCSharedLockCtx>(static_cast<uintptr_t>(lockPtr))) != 0 ? 1 : 0;
}

JGDT_EXPORT void jgdt_tracy_shared_lock_after_lock(uint64_t lockPtr) {
    if (lockPtr != 0ULL) {
        ___tracy_after_lock_shared_lockable_ctx(
            reinterpret_cast<TracyCSharedLockCtx>(static_cast<uintptr_t>(lockPtr)));
    }
}

JGDT_EXPORT void jgdt_tracy_shared_lock_before_unlock(uint64_t lockPtr) {
    if (lockPtr != 0ULL) {
        ___tracy_before_unlock_shared_lockable_ctx(
            reinterpret_cast<TracyCSharedLockCtx>(static_cast<uintptr_t>(lockPtr)));
    }
}

JGDT_EXPORT void jgdt_tracy_shared_lock_after_try_lock(uint64_t lockPtr, int32_t acquired) {
    if (lockPtr != 0ULL) {
        ___tracy_after_try_lock_shared_lockable_ctx(
            reinterpret_cast<TracyCSharedLockCtx>(static_cast<uintptr_t>(lockPtr)), acquired != 0 ? 1 : 0);
    }
}

JGDT_EXPORT int32_t jgdt_tracy_shared_lock_before_shared_lock(uint64_t lockPtr) {
    if (lockPtr == 0ULL) {
        return 0;
    }
    return ___tracy_before_lock_shared_shared_lockable_ctx(
        reinterpret_cast<TracyCSharedLockCtx>(static_cast<uintptr_t>(lockPtr))) != 0 ? 1 : 0;
}

JGDT_EXPORT void jgdt_tracy_shared_lock_after_shared_lock(uint64_t lockPtr) {
    if (lockPtr != 0ULL) {
        ___tracy_after_lock_shared_shared_lockable_ctx(
            reinterpret_cast<TracyCSharedLockCtx>(static_cast<uintptr_t>(lockPtr)));
    }
}

JGDT_EXPORT void jgdt_tracy_shared_lock_before_shared_unlock(uint64_t lockPtr) {
    if (lockPtr != 0ULL) {
        ___tracy_before_unlock_shared_shared_lockable_ctx(
            reinterpret_cast<TracyCSharedLockCtx>(static_cast<uintptr_t>(lockPtr)));
    }
}

JGDT_EXPORT void jgdt_tracy_shared_lock_after_try_shared_lock(uint64_t lockPtr, int32_t acquired) {
    if (lockPtr != 0ULL) {
        ___tracy_after_try_lock_shared_shared_lockable_ctx(
            reinterpret_cast<TracyCSharedLockCtx>(static_cast<uintptr_t>(lockPtr)), acquired != 0 ? 1 : 0);
    }
}

JGDT_EXPORT void jgdt_tracy_shared_lock_custom_name(uint64_t lockPtr, const char* name) {
    if (lockPtr == 0ULL || name == nullptr) {
        return;
    }
    ___tracy_custom_name_shared_lockable_ctx(
        reinterpret_cast<TracyCSharedLockCtx>(static_cast<uintptr_t>(lockPtr)), name, cstr_len(name));
}

JGDT_EXPORT void jgdt_tracy_gpu_new_context(
    int64_t gpuTime, float period, int32_t contextId, int32_t flags, int32_t type) {
    struct ___tracy_gpu_new_context_data data{};
    data.gpuTime = gpuTime;
    data.period = period;
    data.context = static_cast<uint8_t>(contextId);
    data.flags = static_cast<uint8_t>(flags);
    data.type = static_cast<uint8_t>(type);
    ___tracy_emit_gpu_new_context(data);
}

JGDT_EXPORT void jgdt_tracy_gpu_context_name(int32_t contextId, const char* name) {
    if (name == nullptr) {
        return;
    }
    struct ___tracy_gpu_context_name_data data{};
    data.context = static_cast<uint8_t>(contextId);
    data.name = name;
    data.len = static_cast<uint16_t>(cstr_len(name));
    ___tracy_emit_gpu_context_name(data);
}

JGDT_EXPORT void jgdt_tracy_gpu_zone_begin(uint64_t srcLocPtr, int32_t queryId, int32_t contextId) {
    const ___tracy_source_location_data* srcloc = as_srcloc(srcLocPtr);
    if (srcloc == nullptr) {
        return;
    }
    struct ___tracy_gpu_zone_begin_data data{};
    data.srcloc = static_cast<uint64_t>(reinterpret_cast<uintptr_t>(srcloc));
    data.queryId = static_cast<uint16_t>(queryId);
    data.context = static_cast<uint8_t>(contextId);
    ___tracy_emit_gpu_zone_begin(data);
}

JGDT_EXPORT int32_t jgdt_tracy_gpu_zone_begin_checked(
    uint64_t srcLocPtr, int32_t queryId, int32_t contextId, uint64_t connectionId) {
    const ___tracy_source_location_data* srcloc = as_srcloc(srcLocPtr);
    if (srcloc == nullptr || !matches_connection(connectionId)) {
        return 0;
    }
    struct ___tracy_gpu_zone_begin_data data{};
    data.srcloc = static_cast<uint64_t>(reinterpret_cast<uintptr_t>(srcloc));
    data.queryId = static_cast<uint16_t>(queryId);
    data.context = static_cast<uint8_t>(contextId);
    ___tracy_emit_gpu_zone_begin(data);
    return 1;
}

JGDT_EXPORT void jgdt_tracy_gpu_zone_end(int32_t queryId, int32_t contextId) {
    struct ___tracy_gpu_zone_end_data data{};
    data.queryId = static_cast<uint16_t>(queryId);
    data.context = static_cast<uint8_t>(contextId);
    ___tracy_emit_gpu_zone_end(data);
}

JGDT_EXPORT int32_t jgdt_tracy_gpu_zone_end_checked(
    int32_t queryId, int32_t contextId, uint64_t connectionId) {
    if (!matches_connection(connectionId)) {
        return 0;
    }
    struct ___tracy_gpu_zone_end_data data{};
    data.queryId = static_cast<uint16_t>(queryId);
    data.context = static_cast<uint8_t>(contextId);
    ___tracy_emit_gpu_zone_end(data);
    return 1;
}

JGDT_EXPORT void jgdt_tracy_gpu_time(int64_t gpuTime, int32_t queryId, int32_t contextId) {
    struct ___tracy_gpu_time_data data{};
    data.gpuTime = gpuTime;
    data.queryId = static_cast<uint16_t>(queryId);
    data.context = static_cast<uint8_t>(contextId);
    ___tracy_emit_gpu_time(data);
}

JGDT_EXPORT int32_t jgdt_tracy_gpu_time_checked(
    int64_t gpuTime, int32_t queryId, int32_t contextId, uint64_t connectionId) {
    if (!matches_connection(connectionId)) {
        return 0;
    }
    struct ___tracy_gpu_time_data data{};
    data.gpuTime = gpuTime;
    data.queryId = static_cast<uint16_t>(queryId);
    data.context = static_cast<uint8_t>(contextId);
    ___tracy_emit_gpu_time(data);
    return 1;
}

JGDT_EXPORT void jgdt_tracy_gpu_calibration(int64_t gpuTime, int64_t cpuDelta, int32_t contextId) {
    struct ___tracy_gpu_calibration_data data{};
    data.gpuTime = gpuTime;
    data.cpuDelta = cpuDelta;
    data.context = static_cast<uint8_t>(contextId);
    ___tracy_emit_gpu_calibration(data);
}

JGDT_EXPORT void jgdt_tracy_gpu_time_sync(int64_t gpuTime, int32_t contextId) {
    struct ___tracy_gpu_time_sync_data data{};
    data.gpuTime = gpuTime;
    data.context = static_cast<uint8_t>(contextId);
    ___tracy_emit_gpu_time_sync(data);
}

} // extern "C"
