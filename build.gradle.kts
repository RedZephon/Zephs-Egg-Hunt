plugins {
    java
    id("com.gradleup.shadow") version "9.2.2"
}

group = "com.m13"
version = "1.0.0"

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(25))
    }
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://repo.nexomc.com/releases/")
    maven("https://repo.dmulloy2.net/repository/public/")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:26.2.build.112-stable")
    compileOnly("com.nexomc:nexo:1.0.0")
    compileOnly("com.comphenix.protocol:ProtocolLib:5.3.0")
}

tasks {
    compileJava {
        options.encoding = "UTF-8"
        options.release.set(25)
        options.compilerArgs.add("-Xlint:deprecation")
    }
    jar {
        archiveBaseName.set("EggHunt")
    }
    shadowJar {
        archiveBaseName.set("EggHunt")
        archiveClassifier.set("")
    }
    processResources {
        filesMatching("plugin.yml") {
            expand("version" to project.version)
        }
    }
}
