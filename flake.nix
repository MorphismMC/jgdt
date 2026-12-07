{
  description = "Development environment for jgdt";

  inputs = {
    nixpkgs.url = "github:NixOS/nixpkgs/nixpkgs-unstable";
  };

  outputs =
    { nixpkgs, ... }:
    let
      systems = [
        "x86_64-linux"
        "aarch64-linux"
        "x86_64-darwin"
        "aarch64-darwin"
      ];
      forEachSystem = nixpkgs.lib.genAttrs systems;
    in
    {
      devShells = forEachSystem (
        system:
        let
          pkgs = import nixpkgs { inherit system; };
          jdk25 = pkgs.jdk25;
          hasJdk8 = pkgs ? jdk8 && pkgs.jdk8.meta.available;
        in
        {
          default = pkgs.mkShell {
            # Keep only JDK 25 on PATH so `java`/`javac` default to Java 25.
            # JDK 8 is exposed via JDK8_HOME for `-Pjgdt.testJavaVersion=8`.
            # gnutar + xz are required by ZigToolchainService to extract zig .tar.xz.
            packages = [
              jdk25
              pkgs.gnutar
              pkgs.xz
            ];

            env = {
              JAVA_HOME = "${jdk25.home}";
              JDK25_HOME = "${jdk25.home}";
            }
            // pkgs.lib.optionalAttrs hasJdk8 {
              JDK8_HOME = "${pkgs.jdk8.home}";
            };

            shellHook = ''
              echo "jgdt dev shell: $(java -version 2>&1 | head -n 1)"
            '';
          };
        }
      );
    };
}
