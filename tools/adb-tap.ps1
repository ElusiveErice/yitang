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

  【为什么要往上找可点击的祖先】
  Compose 里 clickable 挂在按钮外层节点上，里面的 Text 自己不是 clickable。
  同一段文字又常常同时出现在按钮和说明文字里（说明里会写「点『都留着』」），
  只按「自己有 clickable 属性」筛，会筛空，然后退回按子串取第一个——
  正好取到那段说明，点了没反应，还以为是功能坏了。
  所以：文字命中之后，往上找最近的可点击祖先，点它的中心。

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
    $r = Invoke-Adb @('shell', 'uiautomator', 'dump', $remote)
    if ($r -match 'dumped to') { break }
    if ($try -eq 3) { throw "uiautomator dump 失败：$r" }
    Start-Sleep -Milliseconds 800
  }
  Invoke-Adb @('pull', $remote, $local) | Out-Null
  if (-not (Test-Path $local)) { throw "拉取布局文件失败：$local" }
  return (Get-Content -LiteralPath $local -Raw -Encoding UTF8)
}

function Get-Bounds {
  param([string]$Raw)
  $m = [regex]::Match($Raw, '\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]')
  if (-not $m.Success) { return $null }
  $x1 = [int]$m.Groups[1].Value; $y1 = [int]$m.Groups[2].Value
  $x2 = [int]$m.Groups[3].Value; $y2 = [int]$m.Groups[4].Value
  if ($x2 -le $x1 -or $y2 -le $y1) { return $null }
  return [pscustomobject]@{
    Raw = "[$x1,$y1][$x2,$y2]"
    CX = [int](($x1 + $x2) / 2)
    CY = [int](($y1 + $y2) / 2)
    W = $x2 - $x1
    H = $y2 - $y1
  }
}

function Get-Nodes {
  param([string]$Xml)
  $list = New-Object System.Collections.Generic.List[object]
  $doc = New-Object System.Xml.XmlDocument
  $doc.LoadXml($Xml)

  foreach ($n in $doc.SelectNodes('//node')) {
    $t = [System.Net.WebUtility]::HtmlDecode($n.GetAttribute('text'))
    $d = [System.Net.WebUtility]::HtmlDecode($n.GetAttribute('content-desc'))
    $own = Get-Bounds $n.GetAttribute('bounds')
    if (-not $own) { continue }

    # 往上找最近的可点击祖先；找不到就用自己（比如整块可点的卡片，文字就是入口）
    $anc = $n
    $hit = $null
    while ($anc -and $anc.NodeType -eq 'Element') {
      if ($anc.GetAttribute('clickable') -eq 'true') {
        $hit = Get-Bounds $anc.GetAttribute('bounds')
        if ($hit) { break }
      }
      $anc = $anc.ParentNode
    }

    $list.Add([pscustomobject]@{
        Text = $t
        Desc = $d
        Bounds = $own.Raw
        CX = $own.CX
        CY = $own.CY
        # 真正要点的位置：有可点击祖先就点祖先的中心，否则点自己
        TapX = if ($hit) { $hit.CX } else { $own.CX }
        TapY = if ($hit) { $hit.CY } else { $own.CY }
        Clickable = [bool]$hit
      })
  }
  return $list
}

function Select-Nodes {
  param($Nodes, [string]$Pattern, [switch]$ExactMatch)
  if (-not $Pattern) { return $Nodes }
  return @($Nodes | Where-Object {
      if ($ExactMatch) { $_.Text -eq $Pattern -or $_.Desc -eq $Pattern }
      else { ($_.Text -and $_.Text -match $Pattern) -or ($_.Desc -and $_.Desc -match $Pattern) }
    })
}

function Show-Nodes {
  param($Nodes)
  $arr = @($Nodes)
  if ($arr.Count -eq 0) { Write-Output '（没有匹配的控件）'; return }
  $i = 0
  $rows = foreach ($n in $arr) {
    [pscustomobject]@{
      '#' = $i; Text = $n.Text; Desc = $n.Desc; Bounds = $n.Bounds
      TapX = $n.TapX; TapY = $n.TapY; Clickable = $n.Clickable
    }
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

# 文字命中的地方可能一大半是说明文字（「点『都留着』」里的那一句）。
# 有能点的就只在能点的里面挑，挑不到才退回全部——这时点了也是白点，但至少不会点错位置
$actionable = @($matches | Where-Object { $_.Clickable })
if ($actionable.Count -gt 0) {
  if ($actionable.Count -lt $matches.Count) {
    Write-Output ("「{0}」命中 {1} 处，其中 {2} 处可点，只在可点的里面选" -f $Text, $matches.Count, $actionable.Count)
  }
  $matches = $actionable
} else {
  Write-Output ("注意：「{0}」命中了 {1} 处，但没有一处能点" -f $Text, $matches.Count)
}

if ($Index -ge $matches.Count) {
  throw "「$Text」只匹配到 $($matches.Count) 个，取不到第 $Index 个（从 0 开始）。"
}

$target = @($matches)[$Index]
Write-Output ("点击「{0}」于 ({1},{2})  bounds={3}" -f ($target.Text + $target.Desc), $target.TapX, $target.TapY, $target.Bounds)
Invoke-Adb @('shell', 'input', 'tap', "$($target.TapX)", "$($target.TapY)") | Out-Null

if ($TypeText) {
  Start-Sleep -Milliseconds 500
  Invoke-Adb @('shell', 'input', 'text', $TypeText) | Out-Null
  Write-Output "已输入：$TypeText"
}
