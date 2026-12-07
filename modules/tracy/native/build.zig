const std = @import("std");
const jgdt = @import("jgdt_native");

pub fn build(b: *std.Build) void {
    jgdt.buildModule(b, .{
        .default_libname = "jgdt_tracy",
        .lang = .cpp,
        .sources = &.{
            "src/jgdt_tracy.cpp",
            "src/jgdt_tracy_client.cpp",
        },
        .flags = &.{
            "-DTRACY_ENABLE",
            "-DTRACY_ON_DEMAND",
            "-DTRACY_FIBERS",
            "-DTRACY_NO_CALLSTACK",
            "-DTRACY_NO_SYSTEM_TRACING",
            "-Wno-unused-parameter",
            "-Wno-missing-field-initializers",
        },
        .windows_libs = &.{ "ws2_32", "dbghelp", "advapi32", "user32", "ole32", "secur32" },
        .linux_libs = &.{ "pthread", "dl" },
        .macos_libs = &.{"pthread"},
        .dep = .{
            .zon_name = "tracy",
            .includes = &.{"public"},
            .licenses = &.{
                .{ .from = "LICENSE", .to = "tracy/LICENSE" },
                .{ .from = "public/libbacktrace/LICENSE", .to = "libbacktrace/LICENSE" },
            },
        },
    });
}
