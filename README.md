\# SafeRide



\*\*An Android road-safety application for motorcycle riders.\*\*



SafeRide uses GPS, smartphone sensors, and a community-based reporting system to help riders become aware of potential road hazards during a ride.



Unlike conventional navigation applications, SafeRide does not require a destination. A rider can start a ride and receive warnings about hazards detected in the direction of travel.



\## Features



\- \*\*Ride tracking:\*\* Records ride duration, distance, speed, and GPS location using the Fused Location Provider.

\- \*\*Road hazard detection:\*\* Searches an offline dataset of 3,976 valid road-hazard records for hazards near the rider.

\- \*\*Direction estimation:\*\* Uses successive GPS locations to estimate the direction of travel and identify hazards ahead.

\- \*\*Voice warnings:\*\* Uses Android TextToSpeech to provide advance and close-range hazard alerts.

\- \*\*Road-condition monitoring:\*\* Processes accelerometer readings to identify possible impacts and repeated vibrations associated with rough road conditions.

\- \*\*Ride history:\*\* Saves ride details, route points, and road-condition events locally using Room.

\- \*\*Map visualization:\*\* Displays the rider's position, hazard locations, sensor observations, and recorded routes.

\- \*\*Community hazard intelligence:\*\* Allows consenting riders to contribute eligible observations. Backend logic evaluates reports from independent riders before promoting reliable hazards to shared information.



\## Tech Stack



| Area | Technologies |

|---|---|

| Language | Kotlin |

| UI | Jetpack Compose, Material 3 |

| Architecture | Repository-based modular architecture |

| Navigation | Navigation Compose |

| Location | Fused Location Provider |

| Sensors | Android SensorManager |

| Voice | Android TextToSpeech |

| Local storage | Room, SQLite |

| Authentication | Firebase Authentication |

| Cloud database | Cloud Firestore |

| Backend | Firebase Cloud Functions, TypeScript |

| Maps | MapLibre Native, OpenFreeMap |

| Build | Gradle |

| Testing | JUnit, Firebase Emulator Suite |



\## How It Works



1\. The rider signs in and starts a ride.

2\. SafeRide collects GPS updates through a foreground location service.

3\. The application estimates the direction of travel from successive GPS positions.

4\. Nearby active hazards are checked against a forward detection corridor.

5\. When a relevant hazard is detected, the application can issue a voice warning.

6\. Accelerometer readings are processed during the ride to identify possible road disturbances.

7\. Ride information and detected events are stored locally.

8\. With the rider's consent, eligible road-condition observations can be synchronized with Firebase for community-based evaluation.



\## Hazard Detection



The application currently uses an offline dataset containing 3,976 valid coordinate records.



The direction-based detection logic uses:



\- Forward detection distance: 300 metres.

\- Detection corridor: ±45 degrees.

\- Advance voice warning: 200 metres.

\- Close-range voice warning: 75 metres.



Hazards marked as fixed are excluded from active warnings.



\## Community Hazard Intelligence



The community system is designed to combine observations from multiple riders rather than treating an individual sensor event as a confirmed hazard.



The backend evaluates factors such as:



\- Number of independent contributors.

\- Independent rides.

\- Spatial consistency.

\- Observation severity and quality.

\- Time of observation.

\- Repair and false-positive feedback.



The aggregation and security logic has been tested using the Firebase Emulator Suite. Firestore rules and indexes have been deployed. Live Cloud Functions deployment is still pending.



\## Project Structure



```text

SafeRide/

├── app/

│   └── src/main/

│       ├── java/com/example/saferide/

│       │   ├── data/

│       │   ├── domain/

│       │   ├── navigation/

│       │   ├── service/

│       │   ├── ui/

│       │   └── utils/

│       └── assets/

├── functions/

│   ├── src/

│   └── test/

├── firestore.rules

├── firestore.indexes.json

├── firebase.json

├── build.gradle.kts

└── settings.gradle.kts

```



\## Running the Project



\*\*Requirements\*\*

\- Android Studio

\- Android SDK

\- A compatible JDK

\- A Firebase project



\*\*Setup\*\*



1\. Clone the repository:



&#x20;  ```bash

&#x20;  git clone https://github.com/itsjnanadeep/SafeRide.git

&#x20;  ```



2\. Open the project in Android Studio and allow Gradle synchronization to finish.

3\. Configure Firebase for the Android application using the package name `com.example.saferide`.

4\. Add the appropriate `google-services.json` file under the `app/` directory if it is not already present.

5\. Build and run the application on an Android device.



An internet connection is required for loading the base map tiles.



\## Testing



The current automated test results include:



\- 116 Android/JVM unit tests passed.

\- 5 community aggregation tests passed.

\- 8 Firestore security rules tests passed.

\- 1 Firebase Emulator end-to-end test passed.



The Android debug and instrumentation APKs have also been compiled successfully. Instrumentation tests have not yet been executed on a physical device.



\## Current Status



The core Android application, offline hazard detection, GPS tracking, voice-alert logic, local ride history, map integration, and community intelligence implementation are in place.



Live Cloud Functions deployment and further physical-device integration testing remain outstanding.



\---



\*\*Repository:\*\* \[github.com/itsjnanadeep/SafeRide](https://github.com/itsjnanadeep/SafeRide)

