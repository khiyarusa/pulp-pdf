package dev.pumpkinlabs.pulp

import android.app.Application

/**
 * Pulp's application entry. The dependency graph, native PDFium and the Rust core are all
 * initialised lazily on first use so cold start stays light.
 */
class PulpApplication : Application()
