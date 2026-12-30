# MinimalPool (V1)

A minimalistic 2D Android pool game powered by a realistic 3D-spin billiards physics engine.

## Physics Highlights
- **Full 3D Angular Velocity (`wx, wy, wz`)** on a 2D table plane.
- **Cue Strike Model**: Eccentric tip-offset impulse supporting English (sidespin), draw (backspin), follow (topspin), and realistic squirt/deflection.
- **Cloth Friction & State Transitions**: Automatic transitions between sliding, rolling, and pure spinning states with independent vertical spin decay.
- **Frictional Ball-Ball Collisions**: Implements Collision-Induced Throw (CIT), Spin-Induced Throw (SIT), and 3D spin transfer.
- **Cushion Physics**: Models rail nose height (`1.4 R`), restitution, and tangential friction for authentic running/check English rebound angles.

## Controls
- **Aim & Shoot**: Touch behind the cue ball and drag back to aim and set shot power; release to strike.
- **Spin (English / Draw / Follow)**: Drag the red dot inside the circular cue-ball widget in the bottom-right corner.
- **Ball in Hand**: After a scratch, drag the cue ball to place it and release.
- **RACK**: Tap `RACK` in the top-right corner to reset the table.

## Automated GitHub Releases
Every push to `main` (or manual workflow dispatch) triggers `.github/workflows/build-and-release.yml`, which:
1. Builds the Android APK using Gradle 8.5 and JDK 17.
2. Labels the APK with `V1.<run_number>`.
3. Publishes a new release and uploads the APK to the repository's **Releases** page automatically.
