# Independent SIWIS engine only. Requires Python onnx==1.23.2 and iso639-lang==2.6.3.
[CmdletBinding()]
param([string]$LocalVoice, [switch]$DownloadVoice)
$ErrorActionPreference = 'Stop'
if (!$LocalVoice -and !$DownloadVoice) { throw 'Supply -LocalVoice <directory> or consent with -DownloadVoice.' }
$root = Join-Path $PSScriptRoot '../engine-cache/voice'
$base = 'https://huggingface.co/rhasspy/piper-voices/resolve/3aa81dc90fa03bbac332095ba85e1f705d495d13/fr/fr_FR/siwis/medium'
function Save-SpeechFile($file, $url, $sha, $local = $null) {
    $out = Join-Path $root $file
    if ((Test-Path $out) -and (Get-FileHash $out).Hash -eq $sha) { return }
    New-Item -ItemType Directory -Force (Split-Path $out) | Out-Null
    if ($local) {
        Copy-Item (Join-Path $local (Split-Path $out -Leaf)) "$out.part" -Force
    } else {
        Invoke-WebRequest $url -OutFile "$out.part"
    }
    if ((Get-FileHash "$out.part").Hash -ne $sha) { throw "Checksum mismatch for $file" }
    Move-Item -LiteralPath "$out.part" -Destination $out -Force
}
$runtime = 'sherpa-onnx-static-link-onnxruntime-2.0.4.aar'
$phones = 'piper-phonemize-1.6.1.aar'
Save-SpeechFile "libs/$runtime" "https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/$runtime" '0a8a733aeec4da28f0a22375606ee1c7d8b9c7125babd707a9a0d4e3a3975087'
Save-SpeechFile "libs/$phones" "https://github.com/csukuangfj/piper-phonemize/releases/download/v1.6.1/$phones" 'e8cf1b31c85a199f3258144bc5c4c23b1ce942c3e5ed7fea7dd0d4227980e285'
Save-SpeechFile 'add_meta_data.py' 'https://raw.githubusercontent.com/k2-fsa/sherpa-onnx/v2.0.4/scripts/piper/add_meta_data.py' 'CF636B230E1418483ABDA72825C54C2A846591533CDF5F439DDB8F0BEBAA442F'
$model = 'fr_FR-siwis-medium.onnx'
Save-SpeechFile "original/$model" "$base/$model" 'B1D946FD68D0347155FA59BCE0A018924ABBEF3C1561181DB45CA463D83963EF' $LocalVoice
Save-SpeechFile "original/$model.json" "$base/$model.json" '3B3EFDBCDCAE930C40D8255527170EC5C87BF05E510B67F53D75FD028DF40F43' $LocalVoice
New-Item -ItemType Directory -Force "$root/assets" | Out-Null
Copy-Item "$root/original/$model*" "$root/assets" -Force
Push-Location "$root/assets"
try {
    python -X utf8 ../add_meta_data.py --lang fr_FR --kind medium --name siwis
    if ($LASTEXITCODE -or (Get-FileHash $model).Hash -ne '7A8CAC5CE74BCD785E7AB9303C06039066D52A16F80F7CF20AA315A7957D2E16') {
        throw 'Model metadata conversion failed or produced unexpected bytes'
    }
} finally { Pop-Location }
# Sherpa uses end-of-line to recognize the space token. CRLF would parse that row as digit 3.
$tokens = Join-Path $root 'assets/tokens.txt'
(Get-Content -Raw $tokens).Replace("`r`n", "`n") | Set-Content -NoNewline -Encoding utf8 $tokens
