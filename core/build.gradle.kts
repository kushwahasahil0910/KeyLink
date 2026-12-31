plugins { id("org.jetbrains.kotlin.jvm") }

kotlin { jvmToolchain(17) }

val selfTest by tasks.registering(JavaExec::class) {
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("com.keylink.core.CoreTestKt")
}
tasks.named("check") { dependsOn(selfTest) }
