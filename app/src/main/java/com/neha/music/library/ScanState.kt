package com.neha.music.library

sealed interface ScanState {
    data object Idle : ScanState
    data class Scanning(val booksFound: Int, val total: Int) : ScanState
    data class Completed(val booksFound: Int) : ScanState
    data class Error(val message: String) : ScanState
}
