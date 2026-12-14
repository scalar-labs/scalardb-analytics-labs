/*
 * Copyright Scalar, Inc.
 * SPDX-License-Identifier: Apache-2.0
 */

plugins {
    `java-library`
    alias(libs.plugins.spotless)
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(25))
    }
}

dependencies {
    implementation(platform(libs.spring.boot.dependencies))

    // The Semantic Catalog keeps its records in the Physical Catalog's PostgreSQL database and
    // accesses its own schema directly through Spring Boot JDBC over its own connection pool.
    api(libs.jackson.databind)
    api(libs.jspecify)
    implementation(libs.spring.boot.jdbc)
    implementation(libs.hikaricp)
    runtimeOnly(libs.postgresql)

    testImplementation(platform(libs.spring.boot.dependencies))
    testImplementation(libs.assertj.core)
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.testcontainers.junit.jupiter)
    testImplementation(libs.testcontainers.postgresql)
    // A store that is not PostgreSQL must fail startup; an in-memory DuckDB stands in for one.
    testImplementation(libs.duckdb.jdbc) {
        version { strictly(libs.versions.duckdb.jdbc.get()) }
    }
    testRuntimeOnly(libs.junit.platform.launcher)
    testRuntimeOnly(libs.slf4j.nop)
}

spotless {
    java {
        target("src/*/java/**/*.java")
        licenseHeader(
            """
            /*
             * Copyright Scalar, Inc.
             * SPDX-License-Identifier: Apache-2.0
             */
            """.trimIndent(),
        )
        importOrder()
        removeUnusedImports()
        googleJavaFormat(libs.versions.google.java.format.get())
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.add("-Xlint:all")
}

tasks.test {
    useJUnitPlatform()
}

// The Generator evaluation runs Generators against a real model in the store the store tests use,
// so it is built on the test sources. Its runner is tested in `check`; the evaluation itself runs
// only when its task is named, because it calls a real model.
val evaluation = sourceSets.create("evaluation") {
    val testOutput = sourceSets.test.get().output
    compileClasspath += sourceSets.main.get().output + testOutput
    runtimeClasspath += sourceSets.main.get().output + testOutput
}

configurations.named(evaluation.implementationConfigurationName) {
    extendsFrom(configurations.testImplementation.get())
}
configurations.named(evaluation.runtimeOnlyConfigurationName) {
    extendsFrom(configurations.testRuntimeOnly.get())
}

dependencies {
    "evaluationImplementation"(libs.picocli)
}

val evaluationTest = tasks.register<Test>("evaluationTest") {
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    description = "Tests the Generator evaluation's runner and report, without a model."
    testClassesDirs = evaluation.output.classesDirs
    classpath = evaluation.runtimeClasspath
    useJUnitPlatform()
}

tasks.check {
    dependsOn(evaluationTest)
}

tasks.register<JavaExec>("generatorEvaluation") {
    group = "evaluation"
    description = "Evaluates the language-model Generators against a real model and reports their scores."
    classpath = evaluation.runtimeClasspath
    mainClass.set("com.scalar.db.analytics.labs.semantic.evaluation.Main")
    javaLauncher.set(javaToolchains.launcherFor(java.toolchain))
    // Outside the build directory, so that `clean` keeps earlier runs to compare with. The model
    // and the repeat count are given with --args, which does not replace these.
    val reports = layout.projectDirectory.dir("evaluation-reports").asFile.absolutePath
    val productVersion = project.version.toString()
    argumentProviders.add {
        listOf("--product-version=$productVersion", "--report-directory=$reports")
    }
}
