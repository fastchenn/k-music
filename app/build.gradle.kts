import com.android.build.api.instrumentation.AsmClassVisitorFactory
import com.android.build.api.instrumentation.ClassContext
import com.android.build.api.instrumentation.ClassData
import com.android.build.api.instrumentation.InstrumentationParameters
import com.android.build.api.instrumentation.InstrumentationScope
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "io.github.fastchenn.kmusic"
    compileSdk = 36
    defaultConfig {
        applicationId = "io.github.fastchenn.kmusic"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    lint { abortOnError = true }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}
dependencies {
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-session:1.11.1")
    implementation(project(":decoder-flac"))
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}

androidComponents {
    onVariants { variant ->
        variant.instrumentation.transformClassesWith(DisableMedia3VolumeRamp::class.java, InstrumentationScope.ALL) {}
    }
}

// Media3 1.11.1 changes the PCM itself during the first 20 ms after a flush.
// Keep its buffering and timing, but pass the original buffer directly to the output.
abstract class DisableMedia3VolumeRamp : AsmClassVisitorFactory<InstrumentationParameters.None> {
    override fun isInstrumentable(classData: ClassData): Boolean =
        classData.className == "androidx.media3.exoplayer.audio.DefaultAudioSink"

    override fun createClassVisitor(classContext: ClassContext, nextClassVisitor: ClassVisitor): ClassVisitor =
        object : ClassVisitor(Opcodes.ASM9, nextClassVisitor) {
            private var replacedCalls = 0

            override fun visitMethod(
                access: Int,
                name: String,
                descriptor: String,
                signature: String?,
                exceptions: Array<out String>?,
            ): MethodVisitor {
                val visitor = super.visitMethod(access, name, descriptor, signature, exceptions)
                if (name != "setOutputBuffer" || descriptor != "(Ljava/nio/ByteBuffer;)V") return visitor
                return object : MethodVisitor(Opcodes.ASM9, visitor) {
                    override fun visitMethodInsn(opcode: Int, owner: String, name: String, descriptor: String, isInterface: Boolean) {
                        if (owner == "androidx/media3/exoplayer/audio/DefaultAudioSink" && name == "maybeRampUpVolume" &&
                            descriptor == "(Ljava/nio/ByteBuffer;)Ljava/nio/ByteBuffer;" &&
                            (opcode == Opcodes.INVOKEVIRTUAL || opcode == Opcodes.INVOKESPECIAL)
                        ) {
                            // Drop the invocation receiver and leave the original buffer on the stack.
                            super.visitInsn(Opcodes.SWAP)
                            super.visitInsn(Opcodes.POP)
                            replacedCalls++
                        } else {
                            super.visitMethodInsn(opcode, owner, name, descriptor, isInterface)
                        }
                    }
                }
            }

            override fun visitEnd() {
                check(replacedCalls == 1) { "Media3 changed its PCM volume ramp. Verify the playback samples before updating." }
                super.visitEnd()
            }
        }
}
