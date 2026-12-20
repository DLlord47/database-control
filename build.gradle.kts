import org.jlleitschuh.gradle.ktlint.reporter.ReporterType

plugins {
    kotlin("jvm") version "2.3.10"
    id("ru.yarsu.json-project-properties")
    id("ru.yarsu.application-export-plugin")
    id("org.jlleitschuh.gradle.ktlint") version "14.0.1"
}

group = "ru.yarsu"
version = "1.0"

repositories {
    mavenCentral()
}

dependencies {
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
}

kotlin {
    jvmToolchain(21)
}

ktlint {
    version.set("1.8.0")
    reporters {
        reporter(ReporterType.PLAIN)
    }
}

tasks.withType<JavaExec> {
    standardInput = System.`in`
}

tasks.withType<JavaExec> {
    systemProperty("file.encoding", "UTF-8")
}

tasks.register<JavaExec>("runDbDemo") {
    group = "application"
    description = "Runs the database module demonstration"
    mainClass.set("db.demo.DatabaseDemoKt")
    classpath = sourceSets["main"].runtimeClasspath
}
