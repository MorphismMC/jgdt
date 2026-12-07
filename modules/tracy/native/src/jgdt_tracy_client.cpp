#if defined(_WIN32) && (defined(__aarch64__) || defined(_M_ARM64))
#include <windows.h>
#ifndef ARM64_CNTVCT_EL0
#define ARM64_CNTVCT_EL0 (((3 & 1) << 14) | ((3 & 7) << 11) | ((14 & 15) << 7) | ((0 & 15) << 3) | (2 & 7))
#endif
static inline long long _ReadStatusReg(int reg) {
    long long val = 0;
    if (reg == ARM64_CNTVCT_EL0) {
        __asm__ __volatile__("mrs %0, cntvct_el0" : "=r"(val));
    }
    return val;
}
#endif

#include <cstdint>

#include "TracyClient.cpp"

namespace jgdt_tracy_internal {

uint64_t connection_id() noexcept {
    auto& profiler = tracy::GetProfiler();
    if (!profiler.IsConnected()) {
        return 0ULL;
    }
#ifdef TRACY_ON_DEMAND
    return profiler.ConnectionId();
#else
    return 1ULL;
#endif
}

} // namespace jgdt_tracy_internal
