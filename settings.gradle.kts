pluginManagement {
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
        // GUET 专版：验证码 OCR（Tesseract 4.x 的 Android 绑定）
        maven("https://jitpack.io") {
            mavenContent {
                includeGroupAndSubgroups("com.github.adaptech-cz")
            }
        }
    }
}

rootProject.name = "shiguangschedule"

include(":androidApp")
include(":shared")
include(":desktopApp")