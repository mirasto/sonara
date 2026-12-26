# Only unused code is removed. Readable names keep crash reports useful in an open source app.
-dontobfuscate

# Native code finds these classes and members by name.
-keep class net.zetetic.database.** { *; }
