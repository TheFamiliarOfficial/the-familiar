param(
    [string]$OutDir = "$PSScriptRoot\tts"
)

Add-Type -AssemblyName System.Speech
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

$lines = [ordered]@{
    "behind_you"        = "behind you"
    "dont_look"         = "don't look"
    "i_see_you"         = "I see you"
    "your_name"         = "I know your name"
    "let_me_in"         = "let me in"
    "hello"             = "hello"
    "im_sorry"          = "I'm sorry"
    "look_at_me"        = "look at me"
    "why_did_you_leave" = "why did you leave me"
    "shouldnt_come"     = "you should not have come here"
    "so_dark"           = "it's so dark"
    "already_inside"    = "I am already inside"
    "dont_turn_around"  = "don't turn around"
    "i_can_hear_you"    = "I can hear you"
    "stay"              = "stay"
    "wake_up"           = "wake up"
    "not_alone"         = "you are not alone"
    "closer"            = "come closer"
}

foreach ($entry in $lines.GetEnumerator()) {
    $synth = New-Object System.Speech.Synthesis.SpeechSynthesizer
    $synth.SelectVoice("Microsoft Zira Desktop")
    $synth.Rate = -2
    $synth.Volume = 85
    $path = Join-Path $OutDir ($entry.Key + ".wav")
    $synth.SetOutputToWaveFile($path, (New-Object System.Speech.AudioFormat.SpeechAudioFormatInfo(44100, [System.Speech.AudioFormat.AudioBitsPerSample]::Sixteen, [System.Speech.AudioFormat.AudioChannel]::Mono)))
    $synth.Speak($entry.Value)
    $synth.Dispose()
    Write-Output "wrote $path"
}
