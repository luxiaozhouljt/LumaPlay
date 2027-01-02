# 历史、收藏与搜索

## 用户操作

点底部「我的」，分别从顶部进入「观看历史」和「我的收藏」。空片库和已有记录时都按[导航检查](welcome.md)核对两个入口。离线列表从底部「离线」进入。

筛选时试用片名、来源和多个关键词，比较最近顺序与片名顺序。点击记录进入原影片或查看片源不可用的提示。长按进入管理，取消选择时不改变记录。

## 专用模拟器

按 [SKILL.md](../SKILL.md) 选择调试模拟器，并安装当前的 debug APK。使用无订阅的空白调试实例，确认没有自有测试数据。保持默认 720 × 1520、字号 1.0，保证四条测试记录可见。脚本只操作指定名称和序列号的模拟器。若发现已有数据，改用另一个空白测试实例，不清除原数据。

```powershell
$test = 'app/build/outputs/apk/androidTest/debug'
$metadata = Get-Content "$test/output-metadata.json" -Raw | ConvertFrom-Json
if ($metadata.applicationId -ne 'com.lumaplay.app.debug.test') { throw 'Check the debug test package' }
adb -s $serial install -r --no-streaming "$test/$($metadata.elements[0].outputFile)"
if ($LASTEXITCODE) { throw 'Install the debug test APK' }
python -B -X utf8 tools/library_fixture.py --serial $serial --avd $avd bulk
if ($LASTEXITCODE) { throw 'Check the empty database and the bulk test output' }
$seed = python -B -X utf8 tools/library_fixture.py --serial $serial --avd $avd seed
$seed
if ($LASTEXITCODE -or (($seed -join "`n") -notmatch '(?m)^run=([a-f0-9]{16})$')) { throw 'Check the seed output' }
$fixtureId = $Matches[1]
try {
    python -B -X utf8 tools/library_ui.py --serial $serial --avd $avd --run $fixtureId
    if ($LASTEXITCODE) { throw 'Review build/smoke' }
} finally {
    python -B -X utf8 tools/library_fixture.py --serial $serial --avd $avd cleanup --run $fixtureId
    if ($LASTEXITCODE) { throw 'Check the emulator and preserve the fixture ID for cleanup' }
}
```

- `bulk` 在回滚事务内验证两表各 1,001 个绑定参数，包含重复编号和两个不同的实际条目。同名同影片编号、不同来源的记录互不影响。
- `seed` 加入四条历史及四条收藏。A 和 B 为不同来源的 Orbit，C 为 Forest，D 为 River。标识由脚本生成，用于精确清理。
- `library_ui.py` 先核对两表均为 ABCD，再切换排序、筛选 Orbit、全选两项、取消删除，再次确认删除。清除筛选后应只剩 Forest 和 River。点 Forest 时会提示原片源不可用。进入收藏按 North 筛选应只见一项，取消清空后收藏仍为 ABCD。脚本停止调试应用并从数据库复查历史为 CD、收藏为 ABCD。
- 断开重连后可凭首次输出的 run 标识单独执行 cleanup。只清理该批合成记录。脚本不会清除应用数据、用户偏好或其他批次。

## 补充场景

开启无痕后检查首页与搜索页不展示旧记录，退出无痕后原数据可再用。用自建、无扩展的测试源分别模拟无响应、成功空列表、部分成功及正常返回。搜索中输入新词，确认旧结果不再出现，提交后检查重试与站点筛选。其他系统、读屏和真实外部片源需单独记录，不可计入模拟器合成测试。
