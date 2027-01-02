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

rootProject.name = "ple"

include(":app")
include(":engine")
include(":engine-core")
include(":root")
include(":sdk")
include(":format")
include(":pki")
include(":tools:ple-cli")
include(":tweaks:hello-legacy")
include(":tweaks:genie-news")
include(":tweaks:accuweather")
include(":tweaks:gmaps")
include(":tweaks:play-music")
include(":tweaks:youtube-gdata")
include(":tweaks:google-now")
include(":tweaks:tunein")
include(":tweaks:pinterest")
include(":tweaks:instagram")
include(":tweaks:musically")
include(":tweaks:allegro")
include(":tweaks:demo-lib")
include(":tweaks:hello-repo")
include(":tweaks:tlsfix")
include(":tweaks:whatsapp")
include(":tweaks:spotify")
include(":tweaks:samsung-keyboard")
include(":tweaks:gecko-webview")
include(":tweaks:touchwiz")
include(":tweaks:vine")
include(":tweaks:youtube-fix")
include(":testapps:oldclient")
include(":third-party:bouncycastle")
