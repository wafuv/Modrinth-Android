-keep class org.commonmark.node.** { *; }

# Tink uses these Error Prone annotations for static analysis.
-dontwarn com.google.errorprone.annotations.CanIgnoreReturnValue
-dontwarn com.google.errorprone.annotations.CheckReturnValue
-dontwarn com.google.errorprone.annotations.Immutable
-dontwarn com.google.errorprone.annotations.RestrictedApi

# Markwon's HTML handler uses Android's StrikethroughSpan without this optional extension.
-dontwarn org.commonmark.ext.gfm.strikethrough.Strikethrough
