# FlagCheckKit for Android

A drop-in relationship agent for dating apps. Your members get a calm second opinion on a conversation and
three replies they can drop straight into your message box.

- Developer guide: https://lanhuhoa-ai.github.io/FlagCheck-Dating-Chat-AI/developers/
- Visual builder (design it by clicking): https://lanhuhoa-ai.github.io/FlagCheck-Dating-Chat-AI/developers/builder.html

Requires Android API 24 and Jetpack Compose.

## Install

`settings.gradle.kts`:

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}
```

`app/build.gradle.kts`:

```kotlin
dependencies {
    implementation("com.github.lanhuhoa-ai:FlagCheckKit-Android:1.0.0")
}
```

## Use

```kotlin
// Once, in Application.onCreate
FlagCheckAgent.configure(this, apiKey = "fc_live_...")

// From your chat screen
FlagCheckAgent.present(
    activity,
    FlagCheckMatchContext(
        matchFirstName = "Alex",
        statedIntent = "Life partner",
        recentMessages = listOf(FlagCheckMessage.match("How did the speech go?"), FlagCheckMessage.me("Great! Coffee Saturday?")),
    ),
) { reply -> chatInput.setText(reply) }
```

You need a FlagCheck partner API key. Request one at lnh.creativestudio@gmail.com. Use of this SDK requires
a FlagCheck partner agreement.
