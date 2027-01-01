package vn.giadinh.tvremote.core

sealed interface Command {
    data object PowerOn : Command
    data object PowerOff : Command
    data class SetVolume(val level: Int) : Command
    data class ChangeVolume(val delta: Int) : Command
    data class Mute(val on: Boolean) : Command
    data class Launch(val query: String) : Command
    data class SearchYouTube(val query: String, val autoPlay: Boolean) : Command
    data class TypeText(val text: String, val submit: Boolean = false) : Command
    data class SwitchInput(val id: String) : Command
    data class Press(val button: String) : Command
    data class SleepTimer(val minutes: Int) : Command
    data object CancelTimer : Command
    data object StartCast : Command
    data object StopCast : Command
    data object Unknown : Command
}
