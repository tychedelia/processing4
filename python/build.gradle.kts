plugins {
    kotlin("jvm") version libs.versions.kotlin
}

repositories {
    mavenCentral()
    google()
    maven("https://jogamp.org/deployment/maven")
}

sourceSets {
    main {
        kotlin {
            srcDirs("src")
        }
    }
    test {
        kotlin {
            srcDirs("test")
        }
    }
}

dependencies {
    implementation(project(":app"))
    implementation(project(":core"))
    implementation(project(":app:utils"))
    implementation(libs.lsp4j)

    testImplementation(kotlin("test"))
    testImplementation(libs.junitJupiter)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}
