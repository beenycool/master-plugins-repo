dependencies {
    compileOnly(project(":plugins:guab-core"))
    // The lease lifecycle test drives the real ActivityService from core.
    testImplementation(project(":plugins:guab-core"))
    testImplementation("io.papermc.paper:paper-api:26.3.build.240-stable")
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.0")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.10.0")
}

tasks.test {
    useJUnitPlatform()
}
