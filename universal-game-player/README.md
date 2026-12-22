# AI Universal Game Player

Isolated Android application module for a voice-first, local-first game assistant.

## Current scope
- Kotlin + Jetpack Compose starter UI.
- Indonesian speech recognition through Android's installed recognition service.
- Spoken status feedback through Android TextToSpeech.
- No screen capture, accessibility gestures, touch automation, game control, cloud AI calls, or autopilot.

## Build
Run from this directory with Gradle 8.9 and Android SDK 35 installed:

`gradle --no-daemon :app:assembleDebug`

The debug APK is produced at `app/build/outputs/apk/debug/app-debug.apk`.

## Safety boundary
Voice input is currently collected as text only. It does not execute game actions. Screen observation and any future controls require separate design, permission, and validation.
