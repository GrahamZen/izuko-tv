plugins {
    kotlin("multiplatform")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

kotlin {
    iosArm64 {
        binaries.framework {
            baseName = "Proto"
            // 动态库: 应用里嵌一份, 不用在 Xcode 那边补 Compose 依赖的系统库
            isStatic = false
        }
    }
    sourceSets {
        iosMain.dependencies {
            implementation("org.jetbrains.compose.runtime:runtime:1.12.1")
            implementation("org.jetbrains.compose.foundation:foundation:1.12.1")
            implementation("org.jetbrains.compose.ui:ui:1.12.1")
            // 同 Izuko: 常驻条与动作面板的玻璃糊页面用它
            implementation("dev.chrisbanes.haze:haze:1.7.2")
        }
    }
}
