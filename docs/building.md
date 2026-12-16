# SWingRDP Build Guide

This document preserves the build section that was previously in README.md (moved 2026-12-17).

- Current product information: [README.md](../README.md) / [README.ja.md](../README.ja.md)
- Historical integrated Runtime build record: [runtime-source-build.md](runtime-source-build.md)
- Current development handoff: [HANDOFF.md](HANDOFF.md)

## ビルド

JDK 17、Android SDK 35、Build Tools 34.0.0、Android NDK 29.0.14206865、CMake 3.22.1、Ninja、Gradle 8.9、Android Gradle Plugin 8.7.3、Kotlin 2.0.21を使用します。Gradle 8.9の配布物と依存の解決に使うGradleキャッシュの modules-2/files-2.1 を `-KotlinCache` に渡してください。Hostは環境に応じたFold情報の取得にJetpack WindowManager 1.3.0を使用します。WingRDPの固定コミット `f2656aa0c01b873eceffe755f3270c03134f9019` に含まれるARM64用のFreeRDP 3.34.2、WinPR、対応するFreeRDPインストールプレフィックスとOpenSSL 1.1.1wのヘッダーが必要です。[再利用元](https://github.com/KAKURITU-P/WingRDP/tree/f2656aa0c01b873eceffe755f3270c03134f9019)

```powershell
# $ndk、$ninja、$freerdpPrefix、$sdk、$signedRuntime、$keystore、$passwordFile はローカルのパス
cmake -S app/src/main/cpp -B build/native -G Ninja `
  "-DCMAKE_MAKE_PROGRAM=$ninja" `
  "-DCMAKE_TOOLCHAIN_FILE=$ndk/build/cmake/android.toolchain.cmake" `
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-28 -DCMAKE_BUILD_TYPE=Release `
  "-DFREERDP_INSTALL_ROOT=$freerdpPrefix" "-DOPENSSL_INCLUDE_DIR=$opensslInclude"
cmake --build build/native
.\release-tools\Build-Apk.ps1 -AndroidSdk $sdk -NativeLibrary build/native/libwingrdp.so `
  -FreeRdpLibraries "$freerdpPrefix/lib" -SignedRuntime $signedRuntime -SigningKeystore $keystore `
  -SigningPasswordFile $passwordFile -KotlinCache $kotlinCache -WorkDirectory build/apk
```


> Editorial note: the original variable list omits `$opensslInclude` and `$kotlinCache`. Both appear in the commands above, and the toolchain paragraph explains them.
