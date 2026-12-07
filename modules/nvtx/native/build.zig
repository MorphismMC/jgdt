const std = @import("std");
const jgdt = @import("jgdt_native");

pub fn build(b: *std.Build) void {
    jgdt.buildModule(b, .{
        .default_libname = "jgdt_nvtx",
        .lang = .c,
        .sources = &.{
            "src/jgdt_nvtx.c",
        },
        .linux_libs = &.{"dl"},
        .dep = .{
            .zon_name = "nvtx",
            .includes = &.{"c/include"},
            .licenses = &.{
                .{ .from = "LICENSE.txt", .to = "nvtx/LICENSE.txt" },
            },
        },
    });
}
