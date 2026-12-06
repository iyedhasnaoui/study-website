package com.studywebsite.model;

/** Result of the virus scan a stored upload has to pass before anyone can fetch it. A null status means "not scanned yet". */
public enum ScanStatus {
    CLEAN,
    INFECTED,
    FAILED
}
