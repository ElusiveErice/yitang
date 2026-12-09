<#
  联调用的 adb 点击助手：按控件文字点，不靠截图猜坐标。

  用法示例：
    # 看当前界面有哪些可点的东西
    .\tools\adb-tap.ps1 -Serial emulator-5554 -Dump

    # 点「立即同步」（等它出现，最多 10 秒）
    .\tools\adb-tap.ps1 -Serial emulator-5554 -Text '立即同步' -WaitSec 10

    # 同名的有多处时按顺序取（0 开始），或用 -Exact 精确匹配
    .\tools\adb-tap.ps1 -Serial emulator-5554 -Text '设置' -Index 1

    # 点完顺手输一串拉丁字符（中文 input text 打不进去）
    .\tools\adb-tap.ps1 -Serial emulator-5554 -Text '账号（坚果云登录邮箱）' -TypeText 'a@b.com'

  为什么不用坐标：软键盘一弹，Compose 弹框会整体上移，按旧坐标点必然错格。
  这个脚本每次都重新 dump 一次布局，拿到控件真实边界再点。

  -Serial 必填，避免打错设备（真机 vs emulator-5554）。
#>
[CmdletBinding()]
param(
  [Parameter(Mandatory = $true)][string]$Serial,
  [string]$Text,
  [int]$Index = 0,
  [int]$WaitSec = 0,
  [switch]$Exact,
  [switch]$Dump,
  [string]$TypeText,
  [switch]$IncludeEmpty
)

$ErrorActionPreference = 'Stop'

$adb = if ($env:ADB) { $env:ADB } else { 'E:\Android\SDK\platform-tools\adb.exe' }
if (-not (Test-Path $adb)) { throw "找不到 adb：$adb（可用环境变量 ADB 指定）" }

$remote = '/sdcard/ui_dump_autotap.xml'
$local = Join-Path $env:TEMP ("ui_dump_{0}.xml" -f ($Serial -replace '[^\w.-]', '_'))

function Invoke-Adb {
  param([string[]]$AdbArgs)
  $out = & $adb -s $Serial @AdbArgs 2>&1 | Out-String
  return $out.Trim()
}

function Get-LayoutXml {
  # uiautomator 偶尔报 "could not get idle state"，重试几次
  for ($try = 1; $try -le 3; $try++) {
    $r = Invoke-Adb -AdbArgs @('shell', 'uiautomator', 'dump', $remote)
    if ($r -match 'dumped to') { break }
    if ($try -eq 3) { throw "uiautomator dump 失败：$r" }
    Start-Sleep -Milliseconds 800
  }
  Invoke-Adb -AdbArgs @('pull', $remote, $local) | Out-Null
  if (-not (Test-Path $local)) { throw "拉取布局文件失败：$local" }
  return (Get-Content -LiteralPath $local -Raw -Encoding UTF8)
}

function Get-Nodes {
  param([string]$Xml)
  $list = New-Object System.Collections.Generic.List[object]
  foreach ($m in [regex]::Matches($Xml, '<node\b[^>]*>')) {
    $tag = $m.Value
    $t = [System.Net.WebUtility]::HtmlDecode(([regex]::Match($tag, '\btext="([^"]*)"').Groups[1].Value))
    $d = [System.Net.WebUtility]::HtmlDecode(([regex]::Match($tag, '\bcontent-desc="([^"]*)"').Groups[1].Value))
    $b = [regex]::Match($tag, '\bbounds="\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]"')
    if (-not $b.Success) { continue }
    $x1 = [int]$b.Groups[1].Value; $y1 = [int]$b.Groups[2].Value
    $x2 = [int]$b.Groups[3].Value; $y2 = [int]$b.Groups[4].Value
    if ($x2 -le $x1 -or $y2 -le $y1) { continue }
    $list.Add([pscustomobject]@{
        Text = $t
        Desc = $d
        Bounds = "[$x1,$y1][$x2,$y2]"
        CX = [int](($x1 + $x2) / 2)
        CY = [int](($y1 + $y2) / 2)
        W = $x2 - $x1
        H = $y2 - $y1
      })
  }
  return $list
}

function Select-Nodes {
  param($Nodes, [string]$Pattern, [switch]$ExactMatch)
  if (-not $Pattern) { return $Nodes }
  $hit = $Nodes | Where-Object {
    ($ExactMatch -and ($_.Text -eq $Pattern -or $_.Desc -eq $Pattern)) -or
    (-not $ExactMatch -and (($_.Text -and $_.Text -match $Pattern) -or ($_.Desc -and $_.Desc -match $Pattern)))
  }
  return @($hit)
}

function Show-Nodes {
  param($Nodes)
  $arr = @($Nodes)
  if ($arr.Count -eq 0) { Write-Output '（没有匹配的控件）'; return }
  $i = 0
  $rows = foreach ($n in $arr) {
    [pscustomobject]@{ '#' = $i; Text = $n.Text; Desc = $n.Desc; Bounds = $n.Bounds; CX = $n.CX; CY = $n.CY }
    $i++
  }
  $rows | Format-Table -AutoSize | Out-String -Width 200
}

# ---- 主流程 ----
$deadline = (Get-Date).AddSeconds([Math]::Max(0, $WaitSec))
$matches = @()
while ($true) {
  $nodes = Get-Nodes (Get-LayoutXml)
  $matches = Select-Nodes -Nodes $nodes -Pattern $Text -ExactMatch:$Exact
  if (-not $Text -or $matches.Count -gt 0 -or (Get-Date) -ge $deadline) { break }
  Start-Sleep -Milliseconds 700
}

if ($Dump -or -not $Text) {
  $show = if ($Text) { $matches } else { $nodes | Where-Object { $_.Text -or $_.Desc -or $IncludeEmpty } }
  Write-Output ("共 {0} 个控件，已列出 {1} 个：" -f $nodes.Count, @($show).Count)
  Show-Nodes @($show)
  if (-not $Text) { return }
}

if ($matches.Count -eq 0) {
  throw "界面上找不到「$Text」（等了 $WaitSec 秒）。可加 -Dump 看当前有哪些控件。"
}
if ($Index -ge $matches.Count) {
  throw "「$Text」只匹配到 $($matches.Count) 个，取不到第 $Index 个（从 0 开始）。"
}

$target = @($matches)[$Index]
Write-Output ("点击「{0}」于 ({1},{2})  bounds={3}" -f ($target.Text + $target.Desc), $target.CX, $target.CY, $target.Bounds)
Invoke-Adb -AdbArgs @('shell', 'input', 'tap', "$($target.CX)", "$($target.CY)") | Out-Null

if ($TypeText) {
  Start-Sleep -Milliseconds 500
  Invoke-Adb -AdbArgs @('shell', 'input', 'text', $TypeText) | Out-Null
  Write-Output "已输入：$TypeText"
}



