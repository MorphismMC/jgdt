const std = @import("std");
const jgdt = @import("jgdt_native");

pub fn build(b: *std.Build) void {
    jgdt.buildModule(b, .{
        .default_libname = "jgdt_itt",
        .lang = .c,
        .sources = &.{
            "src/jgdt_itt.c",
        },
        .flags = &.{
            "-Wno-unused-parameter",
            "-Wno-unused-function",
            "-Wno-sign-compare",
            "-Wno-missing-field-initializers",
        },
        .linux_libs = &.{ "dl", "pthread" },
        .macos_libs = &.{"pthread"},
        .dep = .{
            .zon_name = "ittapi",
            .includes = &.{ "include", "src/ittnotify" },
            .sources = &.{"src/ittnotify/ittnotify_static.c"},
            .licenses = &.{
                .{ .from = "LICENSES/BSD-3-Clause.txt", .to = "ittapi/BSD-3-Clause.txt" },
                .{ .from = "LICENSES/GPL-2.0-only.txt", .to = "ittapi/GPL-2.0-only.txt" },
            },
        },
    });
}
