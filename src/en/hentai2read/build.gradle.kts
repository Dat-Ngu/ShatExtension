import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "Hentai2Read"
    versionCode = 18
    contentWarning = ContentWarning.NSFW

    source {
        name = "Hentai2Read"
        lang = "en"
        baseUrl = "https://hentai2read.com"
    }

    deeplink {
        path("/..*")
    }
}
