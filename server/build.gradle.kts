plugins { kotlin("jvm"); kotlin("plugin.serialization"); application }
java { sourceCompatibility = JavaVersion.VERSION_21; targetCompatibility = JavaVersion.VERSION_21 }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21) } }
application { mainClass.set("il.hafgana.server.MainKt") }
dependencies {
    implementation(project(":scan"))
    testImplementation(kotlin("test-junit"))
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}
