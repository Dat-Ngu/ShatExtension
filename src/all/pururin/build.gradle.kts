import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Pururin"
    versionCode = 11
    contentWarning = ContentWarning.NSFW

    source {
        name = "Pururin"
        lang = "all"
        baseUrl = "https://pururin.me"
    }

    source {
        name = "Pururin"
        lang = "en"
        baseUrl = "https://pururin.me"
    }

    source {
        name = "Pururin"
        lang = "ja"
        baseUrl = "https://pururin.me"
    }
}
