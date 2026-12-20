# Android performance decisions Resources

## Knowledge

- [Android Developers: App startup analysis and optimization](https://developer.android.com/topic/performance/appstartup/analysis-optimization)
  Primary guidance on measuring startup traces and deciding whether work belongs on the startup path. Use when separating first display from later data loading.
- [OkHttp: Timeouts](https://okhttp.org/okhttp-timeouts/)
  Defines connect, read, write, and whole-call timeout budgets. Use when interpreting the app's 10/15/20-second limits.
- [Android Developers: Kotlin coroutines on Android](https://developer.android.com/kotlin/coroutines)
  Explains safe asynchronous work and keeping the UI responsive. Use when deciding how independent quota requests can load concurrently.
- [Kotlin: Concurrent loading tutorial](https://kotlinlang.org/docs/coroutines-tutorial-concurrent-loading.html)
  Demonstrates structured concurrent requests. Use when comparing serial and concurrent quota loading.

## Wisdom (Communities)

No community resource is needed for this lesson; the decision can be grounded in measured app behavior and primary documentation.
