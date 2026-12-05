plugins {
    java
}

group = "com.m13"
version = "1.0.0"
description = "Finders Keepers - seasonal hunts (Christmas presents, Easter eggs, and more)"

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://repo.momirealms.net/releases/")        // CraftEngine
    maven("https://repo.extendedclip.com/releases/")      // PlaceholderAPI
}

dependencies {
    // Matches the running server: Paper 26.3 build 255
    compileOnly("io.papermc.paper:paper-api:26.3.build.255-stable")

    // Optional integrations (softdepend). Vault is reached through the services manager by
    // reflection, so it needs no compile dependency.
    compileOnly("net.momirealms:craft-engine-core:26.9.1") { isTransitive = false }
    compileOnly("net.momirealms:craft-engine-bukkit:26.9.1") { isTransitive = false }
    compileOnly("me.clip:placeholderapi:2.11.6") { isTransitive = false }

    // YamlConfiguration for the reward/theme parsing tests
    testImplementation("io.papermc.paper:paper-api:26.3.build.255-stable")
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.junit.jupiter:junit-jupiter-params")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks {
    compileJava {
        options.encoding = "UTF-8"
        options.release.set(25)
        options.compilerArgs.addAll(listOf("-Xlint:deprecation", "-Xlint:unchecked"))
    }
    compileTestJava {
        options.encoding = "UTF-8"
    }
    test {
        useJUnitPlatform()
    }
    jar {
        archiveBaseName.set("FindersKeepers")
    }
    processResources {
        filesMatching("plugin.yml") {
            expand("version" to project.version)
        }
    }
}
