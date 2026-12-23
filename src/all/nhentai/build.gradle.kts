import io.github.keiyoushi.gradle.api.ContentWarning

plugins {
    alias(kei.plugins.extension)
}

keiyoushi {
    name = "NHentai"
    versionCode = 66
    contentWarning = ContentWarning.NSFW

    source {
        name = "NHentai"
        lang = "en"
        baseUrl = "https://nhentai.net"
    }

    source {
        name = "NHentai"
        lang = "ja"
        baseUrl = "https://nhentai.net"
    }

    source {
        name = "NHentai"
        lang = "zh"
        baseUrl = "https://nhentai.net"
    }

    source {
        name = "NHentai"
        lang = "all"
        baseUrl = "https://nhentai.net"
        id = 7309872737163460316L
    }

    deeplink {
        path("/g/..*")
    }
}
