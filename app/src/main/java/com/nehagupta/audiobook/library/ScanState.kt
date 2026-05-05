package com.nehagupta.audiobook.library

sealed interface ScanState {
    data object Idle : ScanState
    /** total may be 0 because recursive scan cannot pre-count cheaply. */
    data class Scanning(val chaptersFound: Int, val total: Int) : ScanState
    data class Completed(val chaptersFound: Int) : ScanState
    data class Error(val message: String) : ScanState
}
