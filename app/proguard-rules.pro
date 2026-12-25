# JNI: C++ code uses names of these classes and functions
-keep class io.github.richardyusan.a7znext.engine.Native { *; }
-keep interface io.github.richardyusan.a7znext.engine.EngineListener { *; }
-keepclassmembers class * implements io.github.richardyusan.a7znext.engine.EngineListener { *; }
-keep class io.github.richardyusan.a7znext.engine.EngineException { *; }

# Root process: app_process starts the class by name, and calls are sent by names of functions
-keep interface io.github.richardyusan.a7znext.engine.Engine { *; }
-keep class io.github.richardyusan.a7znext.engine.RootServer { *; }

# The project is open source: readable stack traces
-dontobfuscate
