const std = @import("std");
const jgdt = @import("jgdt_native");

pub fn build(b: *std.Build) void {
    jgdt.buildModule(b, .{
        .default_libname = "jgdt_renderdoc",
        .lang = .c,
        .sources = &.{
            "src/jgdt_renderdoc.c",
        },
        .windows_libs = &.{"advapi32"},
        .linux_libs = &.{"dl"},
        .dep = .{
            .zon_name = "renderdoc",
            .includes = &.{"renderdoc/api/app"},
            .licenses = &.{
                .{ .from = "LICENSE.md", .to = "renderdoc/LICENSE.md" },
            },
        },
    });
}
