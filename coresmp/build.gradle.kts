plugins {
    java
    // ./gradlew runServer starts a local Paper 26.3 test server with the plugin installed.
    id("xyz.jpenilla.run-paper") version "3.1.0"
}

val paperVersion: String by project

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://jitpack.io") {
        content { includeGroup("com.github.MilkBowl") }
    }
    maven("https://repo.extendedclip.com/releases/") {
        content { includeGroup("me.clip") }
    }
}

// Libraries that Paper downloads at server start-up (see CoreSMPLoader); compiled against, never shaded.
val runtimeLibraries = listOf(
    "com.zaxxer:HikariCP:7.1.0",
    "org.xerial:sqlite-jdbc:3.54.1.0",
    "com.mysql:mysql-connector-j:9.7.0",
)

dependencies {
    compileOnly("io.papermc.paper:paper-api:$paperVersion")
    compileOnly("com.github.MilkBowl:VaultAPI:1.7.1") {
        exclude(group = "org.bukkit")
    }
    compileOnly("me.clip:placeholderapi:2.12.3") {
        isTransitive = false
    }
    runtimeLibraries.forEach { compileOnly(it) }

    testImplementation("io.papermc.paper:paper-api:$paperVersion")
    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("org.xerial:sqlite-jdbc:3.54.1.0")
    testImplementation("com.zaxxer:HikariCP:7.1.0")
}

tasks {
    compileJava {
        options.encoding = "UTF-8"
        options.release = 25
        options.compilerArgs.addAll(listOf("-Xlint:deprecation", "-Xlint:unchecked"))
    }

    test {
        useJUnitPlatform()
    }

    processResources {
        val props = mapOf(
            "version" to project.version.toString(),
            "libraries" to runtimeLibraries.joinToString(","),
        )
        inputs.properties(props)
        filteringCharset = "UTF-8"
        filesMatching(listOf("paper-plugin.yml", "coresmp-libraries.txt")) {
            expand(props)
        }
    }

    // First start stops and asks you to accept the Minecraft EULA in run/eula.txt.
    runServer {
        minecraftVersion("26.3")
    }
}
