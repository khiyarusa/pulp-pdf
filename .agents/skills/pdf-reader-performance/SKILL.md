---
name: pdf-reader-performance
description: PDF reader performance for Pulp: rendering tiles, zoom, memory on low-end devices, benchmarks.
---
# PDF Reader Performance (Pulp)
- Low-RAM weak phones are the target: tile rendering, bitmap pooling/recycling, bounded caches with explicit caps, cancel stale render jobs, never decode full pages at high zoom.
- Pinch/double-tap anchoring, paged snapping, RTL spreads, rotated pages and tiled zoom must stay correct; add geometry/viewport unit tests for changes.
- Annotations: low-latency ink path, pressure/tilt, palm rejection; keep payload format compatible, recovery from corrupt payloads.
- Measure before claiming: Macrobenchmark/Baseline Profiles, startup, frame timing, annotation latency, memory; record in BENCHMARKS.md with device/API level. Heavy benchmark/build runs on GitHub Actions, not moz1.
