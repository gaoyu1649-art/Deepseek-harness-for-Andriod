plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.prootbox.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.prootbox.app"
        minSdk = 28
        // 关键：≤28 才能落入 untrusted_app_27 SELinux 域，允许 exec app_data_file
        // （Android 10+ 对 targetSdk>=29 强制 W^X，Termux F-Droid 即用 targetSdk 28 存活）
        targetSdk = 28
        // v1.1.0 正式版：修复讨论区 #2656 提示符暗号不匹配（persistent bash 3.5s 卡顿）、
        // #2900 悬空 tool_calls 会话卡死、#2898 启动错误静默；新增升级接口与日志功能
        // v1.2.1：应用图标替换为 DeepSeek 鲸鱼（全套 mipmap + adaptive icon + monochrome）
        // v1.3.0：自适应分辨率 —— 手机（sw<600dp）进入桌面缩放适配模式，
        // 修复 dsh 纯桌面布局在窄屏被横向压缩的问题；平板保持真实视口
        // v1.3.1：LAYOUT_W 640→480（缩放比 0.6→0.81 文字大 45%）+ textZoom 微调
        // v1.3.2：① write 工具 rename 回退（宿主机禁 link 系统调用 EACCES）
        // ② bash 沙箱降级 danger-full-access（宿主机无 bubblewrap/Landlock）
        // ③ 手机强制横屏 + 布局宽度动态化（横屏 iw*1.25 显示更多信息）
        // v1.3.3：修复 v1.3.2 引入的崩溃 —— sandbox mode 改为 DSH_PERMISSION_MODE
        // 环境变量联动（approval+preset 同步），启动时自动重建旧错误配置
        // v1.3.4：回退 v1.3.1~v1.3.3 全部改动（LAYOUT_W=640/textZoom=135/
        // 无 write rename 补丁/无 DSH_PERMISSION_MODE），仅保留手机强制横屏
        // v1.3.5：① write 工具 rename 回退（dsh-fs-local，宿主机禁 link）
        // ② bash-sandbox 运行时自动降级 danger-full-access（宿主机无沙箱
        // 后端，代码层降级不碰配置联动）
        // ③ 按钮失效修复：自适应判定改当前方向 screenWidthDp，横屏手机
        //    走真实视口（fixed 定位按钮坐标不再错位）
        // v1.3.6：按钮失效根治（adb CDP 实证）—— fix15 VIEWPORT_UNITS_FIX_JS
        // 软件渲染下 100vh 探测假阳性（vhPx=0）触发 CSSOM 全量重写，锁死
        // 左侧滚动容器高度致设置面板与会话树重叠，吞掉按钮点击；新增
        // probeSanity 假阳性防护 + RESPONSIVE_ADAPT_JS 布局宽度分层（横屏
        // 1280/竖屏 640）
        // v1.3.7：修复 v1.3.6 回归 —— probeSanity 置于 apply() 入口拦截，
        // 软件渲染下 documentElement.clientHeight 正常但 .pI_x6G_frame
        // 塌陷 0px（黑屏）时被误判"页面正常"直接 return，hfix 高度链也
        // 不修复 → 黑屏。改为 probeSanity 仅拦截 vwfix（CSSOM 重写，防
        // 按钮失效），hfix（高度链，防黑屏）无条件执行
        // v1.3.8：① fix23 前端兜底 —— dsh-better-sidebar 0.13.0 设置面板
        // mask 关闭后残留（挡设置/权限/思考深度按钮点击+设置区滚动）、
        // 面板无滚动容器（选项超视口不可见）；② install-harness.sh 自动
        // 复制主 dsh arm64 pty.node 到 profile node-pty（终端加载失败
        // 免手动修复）
        versionCode = 39
        versionName = "1.5.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }

        // PRoot / rootfs / node 均为 ARM64 构建，仅保留 arm64-v8a
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
    androidResources {
        // rootfs 压缩包以未压缩方式存储，便于 AssetFileDescriptor 获取精确大小用于进度显示
        noCompress += listOf("zst", "zstd")
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            useLegacyPackaging = false
        }
    }

    // externalNativeBuild 已在 ARM64 沙箱中手工绕过：libprootbridge.so 由
    // clang-18 + NDK sysroot 手工交叉编译（见 /tmp/build_native2.sh 思路），
    // 产物直接放在 app/src/main/jniLibs/arm64-v8a/ 打包。
    // 原始 cmake 块保留在下方（注释），因为 cpp/zstd 目录是扁平布局，
    // 与 CMakeLists.txt 假设的 zstd/lib 标准层级不符，在任何机器上都会失败。
    // externalNativeBuild {
    //     cmake {
    //         path = file("src/main/cpp/CMakeLists.txt")
    //         version = "3.22.1"
    //     }
    // }
    ndkVersion = libs.versions.ndk.get()

    // ARM64 沙箱内 NDK 的 llvm-strip 是 x86_64 无法运行，跳过 strip
    packaging {
        jniLibs {
            keepDebugSymbols += "**/*.so"
        }
    }
}

// aapt2：ARM64 沙箱内通过缓存替换法使用 aarch64 版本
// （直接替换 ~/.gradle/caches/.../aapt2 可执行文件，不使用 classifier hack，
//   因为 Google Maven 不存在 linux-aarch64 classifier，会导致解析失败）

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.core)
    implementation(libs.kotlinx.coroutines.android)
    // tar 解包（纯 Java，Android 兼容）
    implementation(libs.commons.compress)
    implementation(libs.commons.io)
    // Shizuku（JS 桥接的高权限命令通道，阶段 4 预留）
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    // SAF 目录桥（DocumentFile）
    implementation(libs.documentfile)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}