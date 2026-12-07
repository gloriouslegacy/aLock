package app.alock.setup

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import app.alock.R
import app.alock.log.HasRunLog
import app.alock.log.Level
import app.alock.log.exportLogs
import app.alock.log.newRunId
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 다른 앱이 보낸 값일 수 있어 4자리 16진수가 아니면 새로 만든다. */
internal fun runIdOrNew(value: String?): String = value?.takeIf(Regex("[0-9a-f]{4}")::matches) ?: newRunId()

/** 준비·안내 화면. 다른 앱도 열 수 있으므로 [EXTRA_FAIL] 은 실패 종류 셋 중 하나일 때만 쓴다. */
class SetupActivity : Activity() {

    private val scope = MainScope()
    private lateinit var run: String
    private val log get() = (application as HasRunLog).log
    private var fail: FailKind? = null
    private var refreshing: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.setup)
        findViewById<View>(R.id.export).setOnClickListener(::export)
        read(savedInstanceState ?: extrasOf(intent))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        read(extrasOf(intent))
    }

    override fun onResume() {
        super.onResume()
        refreshing?.cancel()
        val fail = fail
        refreshing = scope.launch { show(readSetupState(this@SetupActivity, log, run, fail), isFailed = fail != null) }
    }

    override fun onStop() {
        super.onStop()
        // 화면 회전이나 어두운 테마 전환은 떠난 것이 아니다
        if (!isChangingConfigurations) fail = null
    }

    /** onStop 다음에 불리므로 화면을 떠났으면 실패 종류가 저장되지 않는다. */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(EXTRA_FAIL, fail?.name)
        outState.putString(EXTRA_RUN, run)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /** 최근 앱 목록에서 다시 열면 예전 인텐트가 그대로 오므로 쓰지 않는다. */
    private fun extrasOf(intent: Intent): Bundle? =
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) null else intent.extras

    private fun read(values: Bundle?) {
        run = runIdOrNew(values?.getString(EXTRA_RUN))
        fail = failOf(values?.getString(EXTRA_FAIL))
    }

    private fun failOf(name: String?): FailKind? {
        val fail = FailKind.entries.find { it.name == name }
        if (name != null && fail == null) log.write(Level.DEBUG, run, "setup_fail_extra", "result" to "ignored")
        return fail
    }

    private fun show(state: SetupState, isFailed: Boolean) {
        val lift = if (state.isShackleClosed) 0f else -resources.getDimension(R.dimen.shackle_lift)
        val shackle = findViewById<View>(R.id.shackle)
        val content = findViewById<View>(R.id.content)
        // 처음에는 바로 그 모양으로, 화면을 보는 중에 바뀌면 움직여서
        if (content.visibility == View.VISIBLE) shackle.animate().translationY(lift) else shackle.translationY = lift
        content.visibility = View.VISIBLE

        findViewById<ImageView>(R.id.lock_body)
            .setImageResource(if (isFailed) R.drawable.lock_body_failed else R.drawable.lock_body)
        findViewById<View>(R.id.lock).contentDescription = getString(
            when {
                isFailed -> R.string.lock_failed
                state.isShackleClosed -> R.string.lock_closed
                else -> R.string.lock_open
            },
        )
        findViewById<TextView>(R.id.title).text = state.title
        findViewById<TextView>(R.id.text).showOrHide(state.text)

        val items = findViewById<ViewGroup>(R.id.items)
        for (index in 0 until items.childCount) showItem(items.getChildAt(index), state.items.getOrNull(index))

        val primary = findViewById<TextView>(R.id.primary)
        primary.text = state.primary.text
        primary.setOnClickListener { perform(state.primary.action) }
    }

    private fun showItem(view: View, item: SetupItem?) {
        view.visibility = if (item == null) View.GONE else View.VISIBLE
        if (item == null) return
        val (icon, label) = when (item.state) {
            LockFeature.ON -> R.drawable.ic_on to R.string.state_on
            LockFeature.OFF -> R.drawable.ic_off to R.string.state_off
            LockFeature.UNKNOWN -> R.drawable.ic_unknown to R.string.state_unknown
        }
        view.findViewById<ImageView>(R.id.item_icon).setImageResource(icon)
        view.findViewById<TextView>(R.id.item_title).text = item.title
        view.findViewById<TextView>(R.id.item_state).setText(label)
        view.findViewById<TextView>(R.id.item_description).showOrHide(item.description)
        view.setOnClickListener { perform(item.action) }
    }

    private fun TextView.showOrHide(content: String?) {
        text = content
        visibility = if (content == null) View.GONE else View.VISIBLE
    }

    private fun perform(action: SetupAction) {
        if (action == SetupAction.Close) {
            finish()
        } else if (!openScreen(this, log, run, action)) {
            toast(getString(R.string.open_settings_yourself))
        }
    }

    private fun export(button: View) {
        button.isEnabled = false
        scope.launch {
            val message = try {
                withContext(Dispatchers.IO) { exportLogs(this@SetupActivity, log, run) }.message
            } catch (e: IOException) {
                log.write(Level.WARN, run, "export", "result" to "failed", "error" to e.javaClass.simpleName)
                getString(R.string.export_failed)
            }
            button.isEnabled = true
            message?.let(::toast)
        }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    companion object {
        /** 값은 [FailKind] 의 이름. */
        const val EXTRA_FAIL = "fail"
        private const val EXTRA_RUN = "run"

        /** 서비스에서도 열 수 있다. [fail] 이 null 이면 준비 상태만 보인다. [run] 은 이어서 기록할 실행 ID. */
        fun open(context: Context, fail: FailKind?, run: String) {
            context.startActivity(
                Intent(context, SetupActivity::class.java)
                    .putExtra(EXTRA_FAIL, fail?.name)
                    .putExtra(EXTRA_RUN, run)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
