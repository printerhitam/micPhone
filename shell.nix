{ pkgs ? import <nixpkgs> {} }:

let
  platformVersion = "34";
  buildToolsVersion = "34.0.0";
  cmakeVersion = "3.22.1";
  ndkVersion = "26.1.10909125";

  androidPackages = pkgs.androidenv.composeAndroidPackages {
    platformVersions = [ platformVersion ];
    buildToolsVersions = [ buildToolsVersion ];
    cmakeVersions = [ cmakeVersion ];
    abiVersions = [ "arm64-v8a" ];
    includeNDK = true;
    ndkVersion = ndkVersion;
  };
  androidSdk = androidPackages.androidsdk;
  oboeSrc = pkgs.fetchFromGitHub {
    owner = "google";
    repo = "oboe";
    rev = "86165b8249bc22b9ef70b69e20323244b6f08d88";
    hash = "sha256-Ebn7xCHMU7ic60HoOeC/+oAAa/Y+jHyaf4wUFEJogcA=";
  };
in
pkgs.mkShell {
  buildInputs = with pkgs; [
    jdk17
    android-tools
    cmake
    ninja
    gradle
    androidSdk
  ];

  shellHook = ''
    export JAVA_HOME="${pkgs.jdk17.home}"
    export ANDROID_SDK_ROOT="${androidSdk}/libexec/android-sdk"
    export ANDROID_HOME="$ANDROID_SDK_ROOT"
    export ANDROID_NDK_ROOT="$ANDROID_SDK_ROOT/ndk/${ndkVersion}"
    export OBOE_SRC_DIR="${oboeSrc}"

    mkdir -p "$HOME/.android/licenses"
    if [ -d "$ANDROID_SDK_ROOT/licenses" ]; then
      cp "$ANDROID_SDK_ROOT/licenses"/* "$HOME/.android/licenses/" 2>/dev/null || true
    fi

    cat > "$PWD/local.properties" <<EOF
sdk.dir=$ANDROID_SDK_ROOT
EOF

    echo "Android Development Environment Loaded"
    echo "ANDROID_SDK_ROOT=$ANDROID_SDK_ROOT"
    echo "ANDROID_NDK_ROOT=$ANDROID_NDK_ROOT"
    echo "OBOE_SRC_DIR=$OBOE_SRC_DIR"
  '';
}