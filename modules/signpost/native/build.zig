const std = @import("std");
const jgdt = @import("jgdt_native");

pub fn build(b: *std.Build) void {
    jgdt.buildModule(b, .{
        .default_libname = "jgdt_signpost",
        .lang = .c,
        .sources = &.{
            "src/jgdt_signpost.c",
        },
        .macos_libs = &.{"pthread"},
    });
}
