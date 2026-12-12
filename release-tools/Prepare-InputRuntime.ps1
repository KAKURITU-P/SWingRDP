param([Parameter(Mandatory)][string]$RuntimeSource)
$ErrorActionPreference='Stop'
$root=(Resolve-Path $RuntimeSource).Path
function Edit-Source($relative, [scriptblock]$edit) {
    $file=Join-Path $root $relative
    $source=[IO.File]::ReadAllText($file)
    $output=& $edit $source
    if ($output -eq $source) { throw "Expected baseline source in $relative" }
    [IO.File]::WriteAllText($file,$output)
}
Edit-Source 'app/build.gradle.kts' {param($s) $s.Replace('dev.swingrdp.foreground.runtime','dev.swingrdp.input.runtime')}
Edit-Source 'app/src/main/AndroidManifest.xml' {param($s)
    $s.Replace('dev.swingrdp.foreground.runtime','dev.swingrdp.input.runtime').Replace('android:label="NEXTVM"','android:label="SWingRDP Input Runtime (preview)"').Replace('android:name=".MainActivity"'+[char]10+'            android:exported="true"',
               'android:name=".MainActivity"'+[char]10+'            android:exported="false"')
}
Edit-Source 'app/src/debug/AndroidManifest.xml' {param($s)
    $s.Replace('dev.swingrdp.foreground.permission.OPEN_INPUT','dev.swingrdp.permission.OPEN_INPUT').Replace('dev.swingrdp.foreground.permission.SURFACE','dev.swingrdp.permission.EMBED_INPUT').Replace('dev.swingrdp.foreground.host','dev.swingrdp.app').Replace('        <activity', @'
        <service android:name="com.nextvm.core.virtualization.engine.RemoteGuestSurfaceServiceSlot1"
            android:process=":p1" android:exported="true"
            android:permission="dev.swingrdp.permission.EMBED_INPUT" />
        <activity
'@.TrimEnd())
}
$engine='core/virtualization/src/main/java/com/nextvm/core/virtualization/engine'
Edit-Source "$engine/RemoteGuestSurfaceService.kt" {param($s)
    $s=$s.Replace('class RemoteGuestSurfaceService : Service()', 'open class RemoteGuestSurfaceService : Service()')
    $s=$s.Replace('        if (message.what == CLOSE && client?.binder == message.replyTo.binder) {', @'
        if (message.what == STOP) {
            val activity = RemoteGuestContent.current()?.activity
            if (activity != null && activity.javaClass.name.substringBeforeLast('.') == message.data.getString("guest")) {
                release()
                activity.finishAndRemoveTask()
            }
            return true
        }
        if (message.what == CLOSE && client?.binder == message.replyTo.binder) {
'@.TrimEnd())
    $s=$s.Replace('token == null || display == null || article == null)', 'token == null || display == null || article == null || article.activity.javaClass.name.substringBeforeLast(''.'') != data.getString("guest"))')
    $s=$s.Replace('                putString("sentinel", sentinelCheck())','                putString("guest", article.activity.javaClass.name.substringBeforeLast(''.''))')
    $start=$s.IndexOf('    private fun sentinelCheck()')
    $end=$s.IndexOf('    private fun reply(', $start)
    $s=$s.Substring(0,$start)+$s.Substring($end)
    $s=$s.Replace('        const val FAILED = 4','        const val FAILED = 4'+[char]10+'        const val STOP = 5')
    $s=$s.Replace('internal object RemoteGuestContent','class RemoteGuestSurfaceServiceSlot1 : RemoteGuestSurfaceService()'+[char]10+[char]10+'internal object RemoteGuestContent')
    $s.Replace('        currentArticle = Article(activity, view)', @'
        currentArticle = Article(activity, view)
        activity.window.decorView.post {
            if (!activity.isFinishing) {
                activity.startActivity(
                    Intent().setClassName("dev.swingrdp.app", "dev.swingrdp.integration.DisplayActivity")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                )
                activity.moveTaskToBack(true)
            }
        }
'@.TrimEnd()).Replace('dev.swingrdp.foreground.host','dev.swingrdp.app')
}
Edit-Source 'app/src/debug/java/com/nextvm/app/SwingRdpStageOneActivity.kt' {param($s)
    $s.Replace('dev.swingrdp.foreground.host.input','dev.swingrdp.app.input').Replace('                if (source != null) {','                check(source != null) { "Catalog URI required" }'+[char]10+'                if (source != null) {').Replace('engine.launchApp(app.instanceId, true, false, false)','engine.launchApp(app.instanceId, false, false, true)').Replace('                            Log.i(TAG, "Input launch requested via NEXTVM")','                            Log.i(TAG, "Input launch requested via NEXTVM")'+[char]10+'                            finish()')
}
Edit-Source 'core/model/src/main/java/com/nextvm/core/model/ProcessSlot.kt' {param($s) $s.Replace('dev.swingrdp.foreground.runtime','dev.swingrdp.input.runtime')}
