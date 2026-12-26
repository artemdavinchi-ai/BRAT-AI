# BRAT Voice checkpoint — clean F32 base rebuild and thermal test
Date: 2026-12-26

## Current configuration distinction

- **Clean base**: the working F32 reference configuration, without the experimental F16 DAC-weight configuration.
- **Configuration A**: F16 DAC weights with F32 computation/activations. This is a separate experiment and is not the clean base.
- The recent SnakeBeta ON/OFF tests on Configuration A, including the hot run around 42 °C, must not be used as measurements of the clean base.

## Rebuild requested for thermal check

The user asked to rebuild the clean base in order to install it over the currently installed app and run a quick thermal-influence test.

- Branch: `experiment/sb-cross-baseline-clean-1145-2026-12-26`
- Build commit: `148f95cc126a1930123ffe180d4d2b1f74da8ac5`
- Voice CI workflow: #477
- GitHub Actions run ID: `51868456480`
- Run URL: https://github.com/artemdavinchi-ai/BRAT-AI/actions/runs/51868456480
- App versionCode: **1148**
- App versionName: **0.3.5.10.6**
- Previous installed version reported by user: **1146**
- Intended source/configuration: clean F32 base, not Configuration A.
- Intended source change: version metadata only; no math, kernel, scheduling, or model configuration optimization was intended.
- At checkpoint creation, CI status was last observed as **in_progress**. APK artifact and build success are not yet confirmed.

## Test intent and controls

After CI succeeds, user will install APK 1148 and compare synthesis performance under different thermal conditions to identify whether device temperature materially affects RTF/stage timings.

For the comparison:
- Keep the same clean F32 build, model, voice, text, seed, thread count, and diagnostic mode.
- Record device temperature and cooler/charging state for every run.
- Allow the device to reach the intended temperature before each series.
- Do not compare this test directly against Configuration A results.
- Preserve the permanent journal infrastructure: FULL/SUMMARY selectable modes and one final dump at the end of the session.

## Next pending actions

1. Wait for Voice CI #477 to complete.
2. Confirm successful release APK artifact and provide its download link.
3. User installs APK 1148.
4. Run the controlled thermal comparison on the clean F32 base.
5. Record raw logs, per-run RTF, first-chunk latency, stage timings, temperature, and cooler/charging state before drawing conclusions.

## Documentation scope

The earlier Configuration A / F16 / SnakeBeta result report and its checkpoint were written on the Configuration A experiment branch. This checkpoint separately records the clean-base rebuild and upcoming thermal test so the two configurations and their results remain distinguishable.
