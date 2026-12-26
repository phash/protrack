package org.protrack.platform

import org.springframework.modulith.ApplicationModule
import org.springframework.modulith.PackageInfo

/** Technische Dienste für alle Fachmodule (Spec S1-7 4.9); kennt selbst nur `common`. */
@PackageInfo
@ApplicationModule(displayName = "platform", allowedDependencies = ["common"])
class ModuleMetadata
