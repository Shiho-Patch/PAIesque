# PAIesque for Android

A standalone Android application that calculates Personal Activity Intelligence (PAI) scores and resting heart rate (RHR) from heart rate data imported via Gadgetbridge.

[Screenshots](https://codeberg.org/ojrandom/paiesque/wiki)

## Overview

PAIesque is a self-contained Android app that processes heart rate data collected from various fitness trackers and smartwatches through Gadgetbridge. The app focuses on two key health metrics:

- PAI Calculation: Personal Activity Intelligence scores based on NTNU's research
- RHR Analysis: Resting heart rate tracking and trends from your device data

**Personal Activity Intelligence (PAI)** is a scientifically validated health metric that translates heart rate data into a simple weekly score. The research shows that maintaining **100 PAI per week** can significantly reduce cardiovascular disease risk.

This implementation provides:
- **Standalone PAI calculation engine**
- **7-day rolling PAI scores**
- **Optimized performance** with smart interpolation
- **Clean, documented API** for easy integration
- **Ideal for Gadgetbridge integration** (see below)

> **Disclaimer**: This is an independent implementation based on published research principles. It is not affiliated with or endorsed by NTNU CERG. For official PAI scores, use authorized applications.

## Data Flow

```
Your fitness tracker (external)
    ↓ (read by Gadgetbridge)
Gadgetbridge.db (external)
    ↓ (file copy by GadgetbridgeFileImporter)
gadgetbridge.db (internal, read-only) ← GadgetbridgeSyncSource
    ↓ (data sync)  
paiesque.db (internal, read-write)     ← PaiesqueDBManager
    ├── Heart rate data
    ├── PAI calculations  
    ├── RHR calculations
    └── App settings     ← SettingsManager reads/writes from here
```

The app imports heart rate data exported from Gadgetbridge, which supports a wide range of devices including Amazfit, Fitbit, Huawei, Xiaomi, and many other fitness trackers and smartwatches.

## Calculation Details (PAI)

### Core Formula
PAI is calculated using **Heart Rate Reserve (HRR)** intensity:

    Intensity = (HR - restingHR) / (maxHR - restingHR)


### Intensity to PAI Mapping
| Intensity Band | PAI per Minute |
|----------------|----------------|
| < 50% HRR      | 0.0            |
| 50-59% HRR     | 0.2            |
| 60-69% HRR     | 0.5            |
| 70-79% HRR     | 1.0            |
| 80-89% HRR     | 1.5            |
| ≥90% HRR       | 2.0            |

### Daily and Weekly Calculation
- **Daily PAI**: Sum of all second-by-second PAI points
- **7-Day PAI**: Rolling sum of last 7 days' PAI scores

## Gadgetbridge Integration

This PAI calculator could be an ideal candidate for Gadgetbridge integration!

Please see the class org.ojrandom.paiesque.pai.PAICalculator.java .

There's was a feature request to add PAI support to Gadgetbridge:
[Add support to PAI Health](https://codeberg.org/Freeyourgadget/Gadgetbridge/issues/1905)

### Why This Implementation?

- **Lightweight** and efficient for resource-constrained environments
- **Standalone** with no external dependencies
- **Well-tested** calculation logic

### Rationale for a Unified PAI Calculation

To ensure data consistency and comparability, it is crucial to implement a single, standardized PAI algorithm within Gadgetbridge. This approach guarantees that all users, regardless of their device, receive a PAI score calculated from the same formula, allowing for meaningful comparisons across different users and devices.

### Potential Integration Points

1.  **Unified PAI Calculation Engine:** Implement a single, standardized PAI algorithm within Gadgetbridge. This core engine would calculate PAI scores for any device that provides heart rate data, serving two primary purposes:
    *   **For devices without native PAI support:** It enables PAI tracking by processing raw or historical heart rate data.
    *   **For consistency:** It ensures all PAI scores are computed identically, allowing for reliable comparisons across different devices and users.

2.  **Retrospective PAI Analysis:** Utilize the unified calculation engine to generate PAI scores from historical heart rate data stored in the Gadgetbridge database.

## Setup & Building

### Prerequisites
- Android Studio (latest version recommended)
- JDK 11 or higher
- Android SDK Platform 33 or higher
- Git

### Installation

#### Clone the repository

    git clone https://codeberg.org/ojrandom/paiesque
    cd paiesque

#### Open in Android Studio

    android-studio .

#### Or build from command line

    ./gradlew assembleDebug

## References & Research

- **Official PAI Research**: [NTNU CERG PAI Page](https://www.ntnu.edu/cerg/pai)
- **PAI Health**: [Official PAI Health Website](https://www.paihealth.com)
- **Original Study**: Nes et al. (The HUNT Study) - Cardiovascular Health Benefits

## License

MIT License

Copyright (c) 2025 PAIesque Android

*PAI® is a registered trademark. This implementation is provided for educational and research purposes.*

## Contributing

Contributions are welcome! Please feel free to submit pull requests or open issues for:
- Bug fixes
- Performance improvements
- Enhanced documentation
- Gadgetbridge integration progress

---

**Maintainer**: OJ Random  
**License**: MIT  
**Status**: Active Development
