plugins {
    java
}

group = "fr.slipers"
version = providers.gradleProperty("pluginVersion").get()

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:26.4.1.build.74-alpha")
    // Partie proxy (même jar) : chargée seulement par Velocity, voir fr.slipers.xsmp.proxy
    compileOnly("com.velocitypowered:velocity-api:4.4.1")

    testImplementation("io.papermc.paper:paper-api:26.4.1.build.74-alpha")
    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}


tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(25)
    options.compilerArgs.addAll(listOf("-Xlint:deprecation", "-Xlint:unchecked"))
}

// Pack de ressources (badges, emojis) : zip reproductible, identique sur toutes les machines
// (sans compression, dates fixes, ordre trié). Le même fichier est mis dans le jar et publié
// sur le repo public Slipers/XSMP-pack par scripts/release.ps1 : son sha1 doit correspondre.
val packZip by tasks.registering(Zip::class) {
    from("src/main/resources/pack")
    archiveFileName.set("xsmp-pack.zip")
    destinationDirectory.set(layout.buildDirectory.dir("pack"))
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
    includeEmptyDirs = false
    entryCompression = ZipEntryCompression.STORED
    filePermissions { unix("rw-r--r--") }
    dirPermissions { unix("rwxr-xr-x") }
}

tasks.processResources {
    val props = mapOf("version" to project.version.toString())
    inputs.properties(props)
    filteringCharset = "UTF-8"
    filesMatching(listOf("plugin.yml", "velocity-plugin.json")) {
        expand(props)
    }
    exclude("pack/**")
    from(packZip)
}

tasks.jar {
    // Nom fixe : l'auto-update remplace le fichier via le dossier plugins/update/
    archiveFileName.set("XSMP.jar")
}
