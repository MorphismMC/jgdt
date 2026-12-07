const std = @import("std");
const jgdt = @import("jgdt_native");

pub fn build(b: *std.Build) void {
    jgdt.buildModule(b, .{
        .default_libname = "jgdt_pix",
        .lang = .c,
        .sources = &.{
            "src/jgdt_pix.c",
        },
        .includes = &.{"include"},
        .repo_licenses = &.{
            .{ .from = "include/PIX-LICENSE.txt", .to = "pix/PIX-LICENSE.txt" },
        },
    });
}
