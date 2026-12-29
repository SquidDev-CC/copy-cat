import java.io.StringReader
import java.util.*

plugins {
    java
    distribution
    id("cc-tweaked.node")
    id("cc-tweaked.teavm")
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(25))
    }
}

repositories {
    mavenCentral()

    exclusiveContent {
        forRepository {
            maven("https://maven.squiddev.cc")
        }
        filter {
            includeGroup("cc.tweaked")
        }
    }
}

val cctProperties = project.providers.fileContents(project.layout.projectDirectory.file("vendor/CC-Tweaked/gradle.properties")).asText.map {
    val props = Properties()
    props.load(StringReader(it))
    props
}

val filteredCCSources = tasks.register<Sync>("filteredCCSources") {
    from("vendor/CC-Tweaked/projects/core-api/src/main/java")
    from("vendor/CC-Tweaked/projects/core/src/main/java")
    from("vendor/CC-Tweaked/projects/web/src/main/java") {
        exclude("cc/tweaked/web/Main.java")
    }

    into(layout.buildDirectory.dir(name))
}

sourceSets {
    main {
        java.srcDir(filteredCCSources)
        resources.srcDir("vendor/CC-Tweaked/projects/core/src/main/resources")
    }
}

dependencies {
    compileOnly(libs.autoService)
    annotationProcessor(libs.autoService)

    compileOnly(libs.bundles.annotations)
    implementation(libs.cobalt)
    implementation(libs.fastutil)
    implementation(libs.guava)
    implementation(libs.jzlib)
    implementation(libs.netty.http)
    implementation(libs.netty.proxy)
    implementation(libs.netty.socks)
    implementation(libs.slf4j)
    implementation(libs.bundles.teavm.impl)
    runtimeOnly(libs.bundles.teavm.runtime)

    teavm(libs.teavm.tooling)
}

tasks {
    val bundleResources = register<cc.tweaked.gradle.node.JsArchive>("bundleResources") {
        prefix = "data/computercraft/lua/"
        version = cctProperties.map { it["version"] as String }
        input.from("vendor/CC-Tweaked/projects/core/src/main/resources")
        output = layout.buildDirectory.file("teaVM/resources.js")
    }

    val compileTeaVMJs = register<cc.tweaked.gradle.teavm.CompileTeaVM>("compileTeaVMJs") {
        classpath = sourceSets.main.get().runtimeClasspath
        mainClass = "cc.tweaked.web.Main"
        minify = !project.hasProperty("noMinify")
        output = layout.buildDirectory.file("teaVM/classes.js")
    }

    val compileTeaVMWasm = register<cc.tweaked.gradle.teavm.CompileTeaVM>("compileTeaVMWasm") {
        classpath = sourceSets.main.get().runtimeClasspath
        mainClass = "cc.tweaked.web.Main"
        minify = !project.hasProperty("noMinify")
        output = layout.buildDirectory.file("teaVM/classes.wasm")
    }

    val extractWasmModule = register<Copy>("extractWasmModule") {
        group = LifecycleBasePlugin.BUILD_GROUP
        description = "Extract our WASM runtime from the TeaVM jar"

        from(
            configurations.teavmResolvable.map { files ->
                files.map {
                    (if (it.isFile) zipTree(it) else fileTree(it))
                        // We filter the tree now, then extract map to individual files, to ensure the Copy task writes the
                        // files to the root, not to the org/teavm/... folder.
                        .matching { include("org/teavm/backend/wasm/wasm-gc-module-runtime.js") }
                        .elements
                }
            },
        )

        rename { "wasm-gc-runtime.js" }
        into(layout.buildDirectory.dir("teaVM"))
    }


    val genCssTypes = register<Exec>("genCssTypes") {
        dependsOn("npmInstall")

        group = "build"
        description = "Generates type stubs for CSS files"

        inputs.file("src/web/ts/styles.css").withPropertyName("styles.css")
        outputs.file("src/web/ts/styles.css.d.ts").withPropertyName("styles.css.d.ts")

        commandLine("node", "tools/setup.js")
    }

    val rollup = register<cc.tweaked.gradle.node.NpxExec>("rollup") {
        group = "build"
        description = "Combines multiple Javascript files into one"

        dependsOn(genCssTypes)
        inputs.files(bundleResources, compileTeaVMJs, compileTeaVMWasm, extractWasmModule).withPropertyName("teaVM")
        inputs.files(fileTree("src/web")).withPropertyName("sources")
        inputs.file("package-lock.json").withPropertyName("package-lock.json")
        inputs.file("rollup.config.js").withPropertyName("Rollup config")

        outputs.files(fileTree(layout.buildDirectory.dir("web"))).withPropertyName("output")
        outputs.files(fileTree(layout.buildDirectory.dir("webMin"))).withPropertyName("outputMin")

        args = listOf("npx", "rollup", "-c")
    }

    assemble { dependsOn(rollup) }
    assembleDist { dependsOn(rollup) }
}

gradle.projectsEvaluated {
    tasks.withType(JavaCompile::class) {
        options.compilerArgs.addAll(listOf("-Xlint", "-Xlint:-processing"))
    }
}
