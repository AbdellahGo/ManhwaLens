# Explicit build-time preparation only. No app network access or Git weights.
[CmdletBinding()]
param([string]$BenchmarkCache)
$ErrorActionPreference = 'Stop'
$root = Join-Path $PSScriptRoot '../engine-cache'
$det = 'https://huggingface.co/PaddlePaddle/PP-OCRv6_small_det_onnx/resolve/28fe5895c24fd108c19eb3e8479f4ab385fbfc62'
$rec = 'https://huggingface.co/PaddlePaddle/PP-OCRv6_small_rec_onnx/resolve/b8f84f0b80c529de40b4fbb3544b84fa7233a513'
$maven = 'https://repo.maven.apache.org/maven2'
function Save-VerifiedArtifact($path, $uri, $sha) {
    $out = Join-Path $root $path
    if ((Test-Path $out) -and (Get-FileHash $out).Hash -eq $sha) { return }
    New-Item -ItemType Directory -Force (Split-Path $out) | Out-Null
    if ($BenchmarkCache) {
        $source = Join-Path $BenchmarkCache $path
        Copy-Item -LiteralPath $source -Destination "$out.part" -Force
    } else {
        Invoke-WebRequest $uri -OutFile "$out.part"
    }
    if ((Get-FileHash "$out.part").Hash -ne $sha) { throw "Checksum mismatch for $path" }
    Move-Item -LiteralPath "$out.part" -Destination $out -Force
}
Save-VerifiedArtifact 'src/main/assets/models/v6small/det.onnx' "$det/inference.onnx" 'D73E0058B7A8086BBD57F3D10B8BCD4FF95363F67E06E2762B5E814FE9C9410E'
Save-VerifiedArtifact 'src/main/assets/models/v6small/rec.onnx' "$rec/inference.onnx" '5435FD747C9E0EFE15A96D0B378D5BD157E9492ED8FD80EDF08F30D02FA24634'
Save-VerifiedArtifact 'src/main/assets/models/v6small/rec.yml' "$rec/inference.yml" 'AB078671BB49F06228EADCCD34F1BB501E157F7A047095FFB943BA81512C77D1'
Save-VerifiedArtifact 'libs/onnxruntime.aar' "$maven/com/microsoft/onnxruntime/onnxruntime-android/1.21.1/onnxruntime-android-1.21.1.aar" '30E594A4B9246FE3CA25768570E90F71E6D33CEB7B7DD72F92DCD7C267611D3F'
Save-VerifiedArtifact 'libs/opencv.aar' "$maven/org/opencv/opencv/4.12.0/opencv-4.12.0.aar" 'F71846A313388D9DA667A59BE1E921669FCF792D1BA264B3898253CA789BC3F0'
$tinyDet = 'https://huggingface.co/PaddlePaddle/PP-OCRv6_tiny_det_onnx/resolve/2ba1506c0380b8f0b03dd142459aac66d4421f6c'
$tinyRec = 'https://huggingface.co/PaddlePaddle/PP-OCRv6_tiny_rec_onnx/resolve/2612ab37152ae0a677521bae4e1e3d4fb4cf7c30'
Save-VerifiedArtifact 'src/main/assets/models/v6/det.onnx' "$tinyDet/inference.onnx" '193BAB7A04FCA699A6C82E6ABB5B81BDB28177F0ABD4062552B04908DAFB19F8'
Save-VerifiedArtifact 'src/main/assets/models/v6/rec.onnx' "$tinyRec/inference.onnx" '9EF676D6ED3C88256A2D92C640C44F25B0C40947E111B14B8BE8F594091563E6'
Save-VerifiedArtifact 'src/main/assets/models/v6/rec.yml' "$tinyRec/inference.yml" '66170210BAD538E83FFF3C4A3867E547D6BF20B50D64B20347C4B913F3034EA1'
