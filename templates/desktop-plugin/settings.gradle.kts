pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    val sdkGroup = "io.github.kajimi16.ohmyhita"
    repositories {
        exclusiveContent {
            forRepository {
                maven {
                    name = "hitaSdk"
                    url = uri(providers.gradleProperty("hitaSdkRepository").orElse(
                        "https://raw.githubusercontent.com/oh-my-hita/plugin-sdk/master/maven"
                    ).get())
                }
            }
            filter { includeGroup(sdkGroup) }
        }
        mavenCentral()
        google()
    }
}
rootProject.name = "hita-desktop-plugin-template"
