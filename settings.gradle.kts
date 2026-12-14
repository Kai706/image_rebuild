pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "qujing"
include(":engine")
// 没有 Android SDK 的环境（例如只想跑引擎的单元测试）可以加 -PengineOnly 跳过 app 模块
if (!providers.gradleProperty("engineOnly").isPresent) include(":app")
