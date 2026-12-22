/*
 * Copyright (C) 2024-2026 OpenAni and contributors.
 *
 * 此源代码的使用受 GNU AFFERO GENERAL PUBLIC LICENSE version 3 许可证的约束, 可以在以下链接找到该许可证.
 * Use of this source code is governed by the GNU AGPLv3 license, which can be found at the following link.
 *
 * https://github.com/open-ani/ani/blob/main/LICENSE
 */

import com.android.build.gradle.ProguardFiles.getDefaultProguardFile

plugins {
    id("ani.kmp-compose")
    alias(libs.plugins.kotlin.plugin.serialization)

    // alias(libs.plugins.kotlinx.atomicfu)
    idea
    id("ani.build-config")
}

// 弹弹 play 凭据、TMDB token、交流群可能要换: 走加密的应用配置 (仓库 lists 分支的密文, 应用运行时也会取最新的), 见 build-logic 的 appConfig.kt
val dandanplayAppId = appConfigValue("dandanplay.app.id")
val dandanplayAppSecret = appConfigValue("dandanplay.app.secret")
val tmdbApiToken = appConfigValue("tmdb.api.token")

// 直连 bangumi 的 OAuth 应用 (fork 自己注册的). 回调地址 `ani://bangumi-oauth-callback`.
// 没配置时为空串 —— 登录页会直接告诉用户"这个构建没带凭据", 而不是跳到一个必然报错的授权页.
val bangumiOauthClientId = getPropertyOrNull("ani.bangumi.oauth.client.id") ?: ""
val bangumiOauthClientSecret = getPropertyOrNull("ani.bangumi.oauth.client.secret") ?: ""
// 第二个 bgm 应用: 回调注册在 Worker 上, 手机授权完由 Worker 跳回电视 (见 BangumiOAuthRelay)
val bangumiOauthRelayClientId = getPropertyOrNull("ani.bangumi.oauth.relay.client.id") ?: ""
val bangumiOauthRelayClientSecret = getPropertyOrNull("ani.bangumi.oauth.relay.client.secret") ?: ""
val sentryDsn = getPropertyOrNull("ani.sentry.dsn") ?: ""
// 交流群: 只给装了应用的人看, 明文不进仓库与 CI. 没配就是空, 界面上不显示
val chatQqGroupId = appConfigValue("chat.qq.id")
val chatQqGroupLink = appConfigValue("chat.qq.link")
val chatTelegramLink = appConfigValue("chat.telegram.link")
val appConfigKey = appConfigKey()
val analyticsKey = getPropertyOrNull("ani.analytics.key") ?: ""
val distroChannel = getPropertyOrNull("ani.distro.channel") ?: "default"

// 性能对比包等 release 包也带 Web 控制台的「调试」组 (-Pani.devConsole=true); debug 包总是带
val devConsole = getPropertyOrNull("ani.devConsole") == "true"

// 构建时的 git 分支 / commit, 在 "关于 > 构建信息" 里展示. 见 build-logic 的 git.kt.
val currentGitInfo = gitInfo.get()

// 本项目的 GitHub 仓库 (见 gradle.properties). 应用里的项目链接、UA 与镜像清单都按它拼地址.
val projectRepository = getProperty("ani.repository")
// 更新时只装 release 里这个前缀的 APK (见 gradle.properties).
val updateAssetPrefix = getProperty("ani.update.asset.prefix")
// 检查更新、下载安装包的仓库, 默认就是本项目的仓库. 发版前真机走一遍更新时用 -P 或 local.properties 指到测试仓库.
val updateRepository = getPropertyOrNull("ani.update.repository") ?: projectRepository

kotlin {
    android {
        namespace = "me.him188.ani.app.platform"
        // TODO AGP Migration: Test package optimization
        optimization {
            minify = false
            keepRules.apply {
                files(
                    getDefaultProguardFile("proguard-android-optimize.txt", layout.buildDirectory),
                    *sharedAndroidProguardRules(),
                )
            }
        }
    }

    sourceSets.commonMain.dependencies {
        api(projects.utils.platform)
        api(projects.app.shared.appLang)
        api(libs.kotlinx.coroutines.core)
        api(projects.danmaku.danmakuApi)
        api(libs.kotlinx.collections.immutable)

        api(libs.compose.lifecycle.viewmodel.compose)
        api(libs.compose.lifecycle.runtime.compose)
        api(libs.compose.navigation.compose)
        api(libs.compose.navigation.runtime)
        api(libs.compose.navigation3.runtime)
        api(libs.kotlinx.serialization.json)
        api(libs.compose.material3.adaptive.core)
        api(libs.compose.material3.adaptive.layout)
        api(libs.compose.material3.adaptive.navigation0)

        api(libs.koin.core)
        api(projects.utils.analytics)
    }
    sourceSets.commonTest.dependencies {
        implementation(projects.utils.uiTesting)
        implementation(libs.turbine)
    }
    sourceSets.androidMain.dependencies {
        api(projects.utils.buildConfig)
    }
    sourceSets.desktopMain.dependencies {
        implementation(projects.utils.coroutines)
        implementation(projects.utils.macosShare)
        api(libs.jna)
        api(libs.jna.platform)
    }
    sourceSets.iosMain.dependencies {
        // Workaround for CMP bug since 1.8.0. Removing this will cause IDE sync failure and may break ios build.
        api("androidx.performance:performance-annotation:1.0.0-alpha01")
    }
}

//if (bangumiClientDesktopAppId == null || bangumiClientDesktopSecret == null) {
//    logger.warn("bangumi.oauth.client.desktop.appId or bangumi.oauth.client.desktop.secret is not set. Bangumi authorization will not work. Get a token from https://bgm.tv/dev/app and set them in local.properties.")
//}

/// BUILD CONFIG

buildConfig {
    packageName.set("me.him188.ani.app.platform")
    className.set("AniBuildConfig")
    outputDir.set(layout.buildDirectory.dir("generated/buildconfig"))

    // Desktop platform configuration
    fun BuildConfigPlatform.firebaseFields() {
        fun getProp(name: String): String {
            return if (enableFirebase) {
                getProperty(name).also {
                    check(it.isNotBlank()) { "Local property '$name' is not set. You must either set it or disable `ani.enable.firebase`." }
                }
            } else {
                ""
            }
        }
        stringField("firebaseGAAppId", getProp("firebase.ga.app.id"), isOverride = false)
//        stringField("firebaseApiKey", getProp("firebase.api.key"), isOverride = false)
        //            stringField("firebaseStorageBucket", getProperty("firebase.storage.bucket"), isOverride = false)
        //            stringField("firebaseProjectId", getProperty("firebase.project.id"), isOverride = false)
        //            stringField("firebaseGATrackingId", getProperty("firebase.ga.tracking.id"), isOverride = false)
        //            
        //            stringField("firebaseGAMeasurementId", getProperty("firebase.ga.measurement.id"), isOverride = false)
        stringField("firebaseGAApiSecret", getProp("firebase.ga.api.secret"), isOverride = false)

        booleanField("analyticsEnabled", enableFirebase)
    }

    fun BuildConfigPlatform.gitFields() {
        stringField("gitBranch", currentGitInfo.branch)
        stringField("gitCommitSha", currentGitInfo.commitSha)
        stringField("gitCommitTime", currentGitInfo.commitTime)
    }

    // iOS: 版本号与 git 信息不编进去, 运行时从 Info.plist 读 (app/ios 的 patchInfoPlist 写进去, 见 iosMain 的 IosBundleInfo)。
    // 同一份代码不管从哪个提交、按什么版本号编, 编出来的 framework 都一样: 发版打 tag 时全优化的链接 (要几个小时) 直接用之前编好的
    fun BuildConfigPlatform.iosBundleFields() {
        expressionField("versionName", "IosBundleInfo.versionName")
        expressionField("gitBranch", "IosBundleInfo.string(IosBundleInfo.GIT_BRANCH)")
        expressionField("gitCommitSha", "IosBundleInfo.string(IosBundleInfo.GIT_COMMIT_SHA)")
        expressionField("gitCommitTime", "IosBundleInfo.string(IosBundleInfo.GIT_COMMIT_TIME)")
    }

    platform("desktop") {
        stringField("versionName", project.version.toString())
        expressionField(
            "isDebug",
            "System.getenv(\"ANI_DEBUG\") == \"true\" || System.getProperty(\"ani.debug\") == \"true\"",
        )
        stringField("dandanplayAppId", dandanplayAppId)
        stringField("dandanplayAppSecret", dandanplayAppSecret)
        stringField("tmdbApiToken", tmdbApiToken)
        stringField("bangumiOauthClientId", bangumiOauthClientId)
        stringField("bangumiOauthClientSecret", bangumiOauthClientSecret)
        stringField("bangumiOauthRelayClientId", bangumiOauthRelayClientId)
        stringField("bangumiOauthRelayClientSecret", bangumiOauthRelayClientSecret)
        stringField("sentryDsn", sentryDsn)
        stringField("distroChannel", distroChannel)
        gitFields()
        stringField("projectRepository", projectRepository)
        stringField("updateAssetPrefix", updateAssetPrefix)
        stringField("updateRepository", updateRepository)
        stringField("chatQqGroupId", chatQqGroupId)
        stringField("chatQqGroupLink", chatQqGroupLink)
        stringField("chatTelegramLink", chatTelegramLink)
        stringField("appConfigKey", appConfigKey)

        firebaseFields()
    }

    // Android platform configuration
    platform("android") {
        stringField("versionName", project.version.toString())
        expressionField("isDebug", "me.him188.ani.buildconfig.AndroidBuildConfig.DEBUG")
        stringField("dandanplayAppId", dandanplayAppId)
        stringField("dandanplayAppSecret", dandanplayAppSecret)
        stringField("tmdbApiToken", tmdbApiToken)
        stringField("bangumiOauthClientId", bangumiOauthClientId)
        stringField("bangumiOauthClientSecret", bangumiOauthClientSecret)
        stringField("bangumiOauthRelayClientId", bangumiOauthRelayClientId)
        stringField("bangumiOauthRelayClientSecret", bangumiOauthRelayClientSecret)
        stringField("sentryDsn", sentryDsn)
        expressionField("distroChannel", "me.him188.ani.buildconfig.AndroidBuildConfig.DISTRO_CHANNEL")
        gitFields()
        stringField("projectRepository", projectRepository)
        stringField("updateAssetPrefix", updateAssetPrefix)
        stringField("updateRepository", updateRepository)
        stringField("chatQqGroupId", chatQqGroupId)
        stringField("chatQqGroupLink", chatQqGroupLink)
        stringField("chatTelegramLink", chatTelegramLink)
        stringField("appConfigKey", appConfigKey)

        booleanField("analyticsEnabled", enableFirebase)
        booleanField("devConsole", devConsole)
    }

    // iOS platform configuration (only if enabled)
    if (enableIos) {
        platform("ios") {
            iosBundleFields()
            booleanField("isDebug", false)
            stringField("dandanplayAppId", dandanplayAppId)
            stringField("dandanplayAppSecret", dandanplayAppSecret)
            stringField("tmdbApiToken", tmdbApiToken)
            // 交流群、应用配置的钥匙、项目与更新仓库: 同安卓 (没写的话取 AniBuildConfig 的默认值 —— 交流群为空串, 「关于」里不列)
            stringField("chatQqGroupId", chatQqGroupId)
            stringField("chatQqGroupLink", chatQqGroupLink)
            stringField("chatTelegramLink", chatTelegramLink)
            stringField("appConfigKey", appConfigKey)
            stringField("projectRepository", projectRepository)
            stringField("updateAssetPrefix", updateAssetPrefix)
            stringField("updateRepository", updateRepository)
        stringField("bangumiOauthClientId", bangumiOauthClientId)
        stringField("bangumiOauthClientSecret", bangumiOauthClientSecret)
        stringField("bangumiOauthRelayClientId", bangumiOauthRelayClientId)
        stringField("bangumiOauthRelayClientSecret", bangumiOauthRelayClientSecret)
            stringField("sentryDsn", sentryDsn)

            val sentryEnabled = (getPropertyOrNull("ani.sentry.ios") ?: "true").toBooleanStrict()
            booleanField("sentryEnabled", sentryEnabled)
            stringField("distroChannel", distroChannel)

            firebaseFields()
        }
    }
}
