# Contributing

1. Fork and create a branch from `main`.
2. `.\gradlew.bat testDebugUnitTest lintDebug` must pass.
3. Sleep-engine changes: add or update a test in `app/src/test/.../sleep/`. If you change a feature,
   update `ml/features.py` to match and retrain.
4. Keep the reliability rules in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md): the hard alarm must
   always stay armed.
5. Open a pull request describing what changed and how you tested it on a watch or emulator.
