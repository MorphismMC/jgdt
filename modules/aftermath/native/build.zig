const std = @import("std");
const jgdt = @import("jgdt_native");

pub fn build(b: *std.Build) void {
    jgdt.buildModule(b, .{
        .default_libname = "jgdt_aftermath",
        .lang = .c,
        .sources = &.{
            "src/jgdt_aftermath.c",
        },
        .linux_libs = &.{ "dl", "pthread" },
    });
}
