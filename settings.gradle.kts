pluginManagement {
    repositories {
        google()
        // Maven Central 官方 GCS 镜像：规避 CI 共享出口 IP 被 repo.maven.apache.org 限流(429)
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        // 备用公共镜像
        maven { url = uri("https://maven.aliyun.com/repository/public") }
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven { url = uri("https://maven-central.storage-download.googleapis.com/maven2/") }
        maven { url = uri("https://maven.aliyun.com/repository/public") }
    }
}
rootProject.name = "PerfectReader"
include(":app")
