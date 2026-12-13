# libxposed loads the module entry class by name from
# META-INF/xposed/java_init.list, so it must survive R8
# shrinking/obfuscation untouched.
-keep class com.an.musemask.MuseMaskModule { *; }

# The module reads/writes JSON with org.json only (no reflective
# field access), and framework reflection targets android.*
# classes, so no other keeps are required. XposedService is
# used through its public API; keep its entry points stable
# for the framework binder.
-keep class io.github.libxposed.service.** { *; }
