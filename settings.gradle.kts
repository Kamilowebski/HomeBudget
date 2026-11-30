pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "HomeBudget"
include(":app", ":core", ":domain", ":database", ":security", ":data", ":network", ":sync")
include(":feature-dashboard", ":feature-transactions", ":feature-receipts", ":feature-statistics", ":feature-budget", ":feature-settings")
