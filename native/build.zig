const std = @import("std");

pub const Lang = enum { c, cpp };

pub const License = struct {
    /// Path relative to the dependency package root (or the module's native/ dir for repo_licenses).
    from: []const u8,
    /// Installed path relative to prefix, under META-INF/licenses/.
    to: []const u8,
};

pub const DepSpec = struct {
    /// Dependency name as declared in the module's native/build.zig.zon.
    zon_name: []const u8,
    /// Include directories added to the compile, relative to package root.
    includes: []const []const u8 = &.{},
    /// C/C++ sources compiled into the library, relative to package root.
    sources: []const []const u8 = &.{},
    /// Upstream license files installed into META-INF/licenses/.
    licenses: []const License = &.{},
};

pub const ModuleSpec = struct {
    default_libname: []const u8,
    lang: Lang,
    /// Handwritten native core sources, relative to the module's native/ directory.
    sources: []const []const u8,
    /// Extra include directories relative to the module's native/ directory.
    includes: []const []const u8 = &.{},
    /// Extra per-module C/C++ flags (defines, warning suppressions).
    flags: []const []const u8 = &.{},
    windows_libs: []const []const u8 = &.{},
    linux_libs: []const []const u8 = &.{},
    macos_libs: []const []const u8 = &.{},
    dep: ?DepSpec = null,
    /// Module-local files installed into META-INF/licenses/ (e.g. the vendored PIX header license).
    repo_licenses: []const License = &.{},
};

const common_flags: []const []const u8 = &.{
    "-fvisibility=hidden",
    "-Wall",
    "-Wextra",
};

const windows_defines: []const []const u8 = &.{
    "-DWIN32_LEAN_AND_MEAN",
    "-DUNICODE",
    "-D_UNICODE",
};

pub fn build(_: *std.Build) void {}

pub fn buildModule(b: *std.Build, spec: ModuleSpec) void {
    const target = b.standardTargetOptions(.{});
    const optimize = b.standardOptimizeOption(.{});

    const libname = b.option([]const u8, "libname", "Output library base name") orelse spec.default_libname;
    const jdk_include_dir = b.option([]const u8, "jdk_include", "Path to $JAVA_HOME/include") orelse
        std.debug.panic("missing -Djdk_include", .{});
    const jni_md_dir = b.option([]const u8, "jni_md", "Directory containing generated jni_md.h") orelse
        std.debug.panic("missing -Djni_md", .{});
    const jni_headers_dir = b.option([]const u8, "jni_headers", "Directory containing javac -h generated headers") orelse
        std.debug.panic("missing -Djni_headers", .{});
    const jni_c_path = b.option([]const u8, "jni_c", "Path to generated jgdt_<mod>_jni.c") orelse
        std.debug.panic("missing -Djni_c", .{});
    const c_abi_include_dir = b.option([]const u8, "c_abi_include", "Directory containing generated jgdt_<mod>.h") orelse
        std.debug.panic("missing -Dc_abi_include", .{});
    const install_subdir = b.option(
        []const u8,
        "install_subdir",
        "Install directory for the shared library, relative to prefix",
    ) orelse "lib";

    const jgdt_native = b.dependency("jgdt_native", .{});
    const dep: ?*std.Build.Dependency = if (spec.dep) |d| b.dependency(d.zon_name, .{}) else null;

    const mod = b.createModule(.{
        .target = target,
        .optimize = optimize,
        .link_libc = true,
        .link_libcpp = spec.lang == .cpp,
        .strip = true,
        .pic = true,
    });

    mod.addIncludePath(jgdt_native.path("common"));
    mod.addIncludePath(.{ .cwd_relative = c_abi_include_dir });
    mod.addIncludePath(.{ .cwd_relative = jdk_include_dir });
    mod.addIncludePath(.{ .cwd_relative = jni_md_dir });
    mod.addIncludePath(.{ .cwd_relative = jni_headers_dir });
    for (spec.includes) |inc| {
        mod.addIncludePath(b.path(inc));
    }

    var flags: std.ArrayList([]const u8) = .empty;
    flags.appendSlice(b.allocator, common_flags) catch @panic("OOM");
    flags.append(b.allocator, switch (spec.lang) {
        .c => "-std=c11",
        .cpp => "-std=c++17",
    }) catch @panic("OOM");
    flags.appendSlice(b.allocator, spec.flags) catch @panic("OOM");
    if (target.result.os.tag == .windows) {
        flags.appendSlice(b.allocator, windows_defines) catch @panic("OOM");
    }

    mod.addCSourceFiles(.{
        .root = b.path("."),
        .files = spec.sources,
        .flags = flags.items,
        .language = switch (spec.lang) {
            .c => .c,
            .cpp => .cpp,
        },
    });

    // Generated JNI shell always compiles as C11 (even for C++ modules like tracy).
    var cflags: std.ArrayList([]const u8) = .empty;
    for (flags.items) |f| {
        if (std.mem.eql(u8, f, "-std=c++17") or std.mem.eql(u8, f, "-std=c11")) continue;
        cflags.append(b.allocator, f) catch @panic("OOM");
    }
    cflags.append(b.allocator, "-std=c11") catch @panic("OOM");
    mod.addCSourceFile(.{
        .file = .{ .cwd_relative = jni_c_path },
        .flags = cflags.items,
        .language = .c,
    });

    if (dep) |d| {
        const dep_spec = spec.dep.?;
        for (dep_spec.includes) |inc| {
            mod.addIncludePath(d.path(inc));
        }
        for (dep_spec.sources) |src| {
            mod.addCSourceFile(.{
                .file = d.path(src),
                .flags = cflags.items,
                .language = .c,
            });
        }
        for (dep_spec.licenses) |lic| {
            const install_file = b.addInstallFile(
                d.path(lic.from),
                b.fmt("META-INF/licenses/{s}", .{lic.to}),
            );
            b.getInstallStep().dependOn(&install_file.step);
        }
    }

    for (spec.repo_licenses) |lic| {
        const install_file = b.addInstallFile(
            b.path(lic.from),
            b.fmt("META-INF/licenses/{s}", .{lic.to}),
        );
        b.getInstallStep().dependOn(&install_file.step);
    }

    const libs = switch (target.result.os.tag) {
        .windows => spec.windows_libs,
        .linux => spec.linux_libs,
        .macos => spec.macos_libs,
        else => &.{},
    };
    for (libs) |lib| {
        mod.linkSystemLibrary(lib, .{});
    }

    const lib = b.addLibrary(.{
        .linkage = .dynamic,
        .name = libname,
        .root_module = mod,
    });
    const install = b.addInstallArtifact(lib, .{
        .dest_dir = .{ .override = .{ .custom = install_subdir } },
        .implib_dir = .disabled,
        .pdb_dir = .disabled,
    });
    b.getInstallStep().dependOn(&install.step);
}
