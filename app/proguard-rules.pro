# Only strip unused code. Optimizing merges Media3's guarded calls to newer Android APIs into code
# that always runs, which crashes on Android 10 and 11.
-dontoptimize
