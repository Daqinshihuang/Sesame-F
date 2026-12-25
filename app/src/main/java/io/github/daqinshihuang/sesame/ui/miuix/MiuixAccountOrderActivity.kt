package io.github.daqinshihuang.sesame.ui.miuix

import android.content.Intent
import android.text.InputType
import android.widget.EditText
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.daqinshihuang.sesame.data.AccountSwitchConfig
import io.github.daqinshihuang.sesame.ui.settings.AccountOrderPolicy
import io.github.daqinshihuang.sesame.ui.settings.MainSavePolicy
import io.github.daqinshihuang.sesame.util.ToastUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.CheckboxLocation
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 宿主包名：「添加」拉起支付宝去登录新账号 */
private const val HOST_PACKAGE = "com.eg.android.AlipayGphone"

/** 列表行固定高度：拖动排序按这个高度换算目标位置，行高不一致会算错（标题+副标题两行） */
private val ROW_HEIGHT = 76.dp

/**
 * 账号切换顺序编辑页：长按拖动排序、左滑删除，保存后写回公共配置文件 config/config_common.json。
 *
 * 账号列表由支付宝侧读取并合并进配置文件（模块启动时自动同步），这里只负责调整顺序。
 * 页首一排「保存 / 添加 / 刷新」：「刷新」请宿主进程重新读取支付宝登录账号并合并进配置；
 * 「添加」拉起支付宝让用户登录新账号，返回本页时自动刷新一次。
 */
class MiuixAccountOrderActivity : MiuixBaseActivity() {

    /** 点过「+」去支付宝登录账号：回到本页时自动刷新列表 */
    var awaitingAddReturn = false

    /** 每次从支付宝返回 +1，用来触发界面重新刷新 */
    val addReturnTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setAppContent {
            AccountOrderScreen(this)
        }
    }

    override fun onResume() {
        super.onResume()
        if (awaitingAddReturn) {
            awaitingAddReturn = false
            addReturnTick.intValue++
        }
    }
}

@Composable
fun AccountOrderScreen(activity: MiuixAccountOrderActivity) {
    val context = LocalContext.current
    // 进入页面时的账号快照；顺序调整在本地做，点「保存」后一次性写回
    // 首次读取放到 IO 线程，避免在首帧组合时于主线程读配置文件
    var accounts by remember { mutableStateOf(emptyList<AccountSwitchConfig.Account>()) }
    var accountsLoaded by remember { mutableStateOf(false) }
    // 进入页面时的账号指纹快照：用来判断有没有未保存改动、刷新结果是否要覆盖本地
    var originalKeys by remember { mutableStateOf(emptyList<String>()) }
    var refreshing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var pendingRefresh by remember { mutableStateOf<List<AccountSwitchConfig.Account>?>(null) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    // 正在被拖动的行：非空时锁住外层滚动，否则拖动会被页面滚动抢走
    var draggingUid by remember { mutableStateOf<String?>(null) }
    var dragDelta by remember { mutableFloatStateOf(0f) }
    // 同一时间只允许一行左滑露出「删除」
    var revealedUid by remember { mutableStateOf<String?>(null) }
    val rowHeightPx = with(LocalDensity.current) { ROW_HEIGHT.toPx() }

    fun currentKeys(list: List<AccountSwitchConfig.Account>): List<String> =
        list.map {
            AccountOrderPolicy.accountKey(it.uid, it.loginId, it.name, it.displayNumber, it.isEnabled)
        }

    fun applyRefreshed(fresh: List<AccountSwitchConfig.Account>) {
        accounts = fresh.map { it.copy() }
        originalKeys = currentKeys(fresh)
    }

    // 有未保存改动时先确认再退出
    fun requestExit() {
        if (accountsLoaded && AccountOrderPolicy.isDirty(originalKeys, currentKeys(accounts))) {
            showDiscardDialog = true
        } else {
            activity.finish()
        }
    }

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) { AccountSwitchConfig.getAccountSwitchAccounts() }
        accounts = loaded.map { it.copy() }
        originalKeys = currentKeys(loaded)
        accountsLoaded = true
    }

    /*
     * 刷新：宿主进程读支付宝账号需要走反射，耗时且只能在宿主进程里做，
     * 这里发一条控制指令过去，再等宿主回一条同步结果。流程见 AccountListSync。
     */
    LaunchedEffect(refreshing) {
        if (!refreshing) {
            return@LaunchedEffect
        }
        val result = AccountListSync.refresh(context)
        val fresh = withContext(Dispatchers.IO) { AccountSwitchConfig.readFresh().accountSwitchAccounts }
        refreshing = false
        if (!accountsLoaded) {
            // 首次加载还没完成：直接采用刷新结果
            applyRefreshed(fresh)
            accountsLoaded = true
            ToastUtil.show(context, result.tip())
            return@LaunchedEffect
        }
        val localDirty = AccountOrderPolicy.isDirty(originalKeys, currentKeys(accounts))
        if (AccountOrderPolicy.listChanged(originalKeys, currentKeys(fresh))) {
            if (localDirty) {
                // 本地还有没保存的顺序调整：先问要不要用刷新结果覆盖
                pendingRefresh = fresh
                ToastUtil.show(context, result.tip())
            } else {
                applyRefreshed(fresh)
                ToastUtil.show(context, result.tip())
            }
        } else {
            // 列表本身没变：保留本地修改，提示里补一句
            ToastUtil.show(
                context,
                if (localDirty) AccountOrderPolicy.withLocalKept(result.tip()) else result.tip()
            )
        }
    }
    // 保存账号顺序要读写公共配置文件，放到 IO 线程执行，避免主线程阻塞；
    // 结果（成功/失败）回到当前组合作用域弹提示，失败时保留编辑内容不退出
    LaunchedEffect(saving) {
        if (!saving) {
            return@LaunchedEffect
        }
        val snapshot = accounts
        val saved = withContext(Dispatchers.IO) {
            AccountSwitchConfig.setAccountSwitchAccounts(snapshot)
        }
        saving = false
        if (saved) {
            ToastUtil.show(context, AccountOrderPolicy.saveSuccessToast())
            activity.finish()
        } else {
            ToastUtil.show(context, MainSavePolicy.failureToast("账号切换顺序"))
        }
    }
    // 从支付宝登录完新账号回来：自动刷新一次，省掉再点一次刷新按钮
    LaunchedEffect(activity.addReturnTick.intValue) {
        if (activity.addReturnTick.intValue > 0) {
            refreshing = true
        }
    }

    // 有未保存改动时，系统返回键与左上角返回都先确认
    BackHandler(enabled = accountsLoaded && pendingRefresh == null && !showDiscardDialog) {
        requestExit()
    }
    pendingRefresh?.let { fresh ->
        ConfirmDialog(
            title = AccountOrderPolicy.refreshOverwriteTitle(),
            text = AccountOrderPolicy.refreshOverwriteText(fresh.size),
            onConfirm = {
                applyRefreshed(fresh)
                pendingRefresh = null
            },
            onDismiss = { pendingRefresh = null },
            confirmText = AccountOrderPolicy.confirmOverwrite(),
            secondaryText = AccountOrderPolicy.keepLocal(),
            onSecondary = { pendingRefresh = null }
        )
    }
    if (showDiscardDialog) {
        ConfirmDialog(
            title = AccountOrderPolicy.discardTitle(),
            text = AccountOrderPolicy.discardText(),
            onConfirm = {
                showDiscardDialog = false
                activity.finish()
            },
            onDismiss = { showDiscardDialog = false },
            confirmText = AccountOrderPolicy.discardConfirm(),
            secondaryText = AccountOrderPolicy.discardCancel(),
            onSecondary = { showDiscardDialog = false }
        )
    }
    Scaffold(
        topBar = {
            LogTopBar(
                title = "账号切换顺序",
                onBack = { requestExit() }
            )
        },
        containerColor = glassPageContainerColor()
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState(), enabled = draggingUid == null)
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            // 保存 / 添加 / 刷新：一排三个纯文字按钮，等间距铺满整行
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                TextButton(
                    text = if (saving) "保存中…" else "保存",
                    enabled = accountsLoaded && !saving,
                    onClick = {
                        if (!accountsLoaded || saving) {
                            return@TextButton
                        }
                        if (accounts.isEmpty()) {
                            ToastUtil.show(context, AccountOrderPolicy.saveEmptyToast())
                            return@TextButton
                        }
                        saving = true
                    }
                )
                TextButton(
                    text = "添加",
                    onClick = { openHostToAddAccount(activity, context) }
                )
                TextButton(
                    text = if (refreshing) "刷新中…" else "刷新",
                    enabled = !refreshing,
                    onClick = { refreshing = true }
                )
            }
            if (!accountsLoaded) {
                SmallTitle(text = "正在读取账号列表…")
            } else if (accounts.isEmpty()) {
                SmallTitle(text = "暂无账号")
                Text(
                    text = "启动模块后会自动读取支付宝已登录账号；也可先在支付宝登录多个账号再回到本页，"
                            + "或点上方「刷新」「添加」。",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                )
                Spacer(Modifier.height(12.dp))
            } else {
                SmallTitle(text = "切号顺序（第 1 个先执行，循环执行；取消勾选则不参与）")
                CardColumn {
                    accounts.forEachIndexed { index, account ->
                        // 必须按 uid 分组：拖动交换后同一行会换到别的下标，
                        // 没有 key 时 Compose 会把「换下来的另一行」当成这一行，
                        // pointerInput 因 key 变化重启，拖到一半手势就断了
                        key(account.uid) {
                            val isDragging = draggingUid == account.uid
                            val dragModifier = Modifier.pointerInput(account.uid, accounts.size) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        draggingUid = account.uid
                                        dragDelta = 0f
                                    },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        dragDelta += amount.y
                                        val from = accounts.indexOfFirst { it.uid == account.uid }
                                        if (from < 0) {
                                            return@detectDragGesturesAfterLongPress
                                        }
                                        // 越过半行就与相邻项交换：交换后视觉位置正好补上一行，
                                        // 从累计位移里扣掉行高，行才会一直粘在手指下面
                                        if (dragDelta > rowHeightPx / 2 && from < accounts.lastIndex) {
                                            accounts = accounts.toMutableList().also {
                                                it.add(from + 1, it.removeAt(from))
                                            }
                                            dragDelta -= rowHeightPx
                                        } else if (dragDelta < -rowHeightPx / 2 && from > 0) {
                                            accounts = accounts.toMutableList().also {
                                                it.add(from - 1, it.removeAt(from))
                                            }
                                            dragDelta += rowHeightPx
                                        }
                                    },
                                    onDragEnd = {
                                        draggingUid = null
                                        dragDelta = 0f
                                    },
                                    onDragCancel = {
                                        draggingUid = null
                                        dragDelta = 0f
                                    }
                                )
                            }
                            SwipeRevealRow(
                                rowKey = account.uid ?: "",
                                revealedKey = revealedUid,
                                onRevealChange = { revealedUid = it },
                                onDelete = {
                                    revealedUid = null
                                    accounts = accounts.filterNot { it.uid == account.uid }
                                    ToastUtil.show(context, AccountOrderPolicy.removedToast())
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(ROW_HEIGHT)
                                    .zIndex(if (isDragging) 1f else 0f)
                                    .graphicsLayer {
                                        translationY = if (isDragging) dragDelta else 0f
                                    }
                                    .background(
                                        if (isDragging) MiuixTheme.colorScheme.surface
                                        else Color.Transparent
                                    )
                                    .then(dragModifier)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // 与会员积分/额外兑换等通用勾选列表同一套样式：勾选框在左，标题＋副标题在右
                                    CheckboxPreference(
                                        title = "${account.displayNumber.takeIf { it > 0 } ?: (index + 1)}. ${account.displayName}",
                                        summary = if (account.isEnabled) "参与自动切号" else "已跳过自动切号",
                                        checked = account.isEnabled,
                                        checkboxLocation = CheckboxLocation.Start,
                                        onCheckedChange = { checked ->
                                            accounts = accounts.map {
                                                if (it.uid == account.uid) {
                                                    it.copy().apply { isEnabled = checked }
                                                } else {
                                                    it
                                                }
                                            }
                                            ToastUtil.show(
                                                context,
                                                AccountOrderPolicy.checkedToast(checked)
                                            )
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                    // 改编号走独立小按钮：长按已用于拖动排序，不能再用长按抢同一个手势
                                    Text(
                                        text = "编号",
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .padding(end = 8.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable {
                                                showDisplayNumberEditor(context, account) { number ->
                                                    accounts = accounts.map {
                                                        if (it.uid == account.uid) {
                                                            it.copy().apply { displayNumber = number }
                                                        } else {
                                                            it
                                                        }
                                                    }
                                                }
                                            }
                                            .padding(horizontal = 8.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

/**
 * 拉起支付宝去登录新账号。
 *
 * <p>添加账号必须走支付宝自己的登录流程（模块拿不到登录态），
 * 这里只负责把用户送过去；回到本页时由 {@link MiuixAccountOrderActivity#onResume} 触发一次自动刷新。
 * 只能用 launcher intent：直接启动支付宝内部页面会被宿主当成外部深链拦掉。
 */
private fun showDisplayNumberEditor(
    context: android.content.Context,
    account: AccountSwitchConfig.Account,
    onSaved: (Int) -> Unit
) {
    val input = EditText(context).apply {
        inputType = InputType.TYPE_CLASS_NUMBER
        setText(if (account.displayNumber > 0) account.displayNumber.toString() else "")
        selectAll()
    }
    android.app.AlertDialog.Builder(context)
        .setTitle("修改显示编号")
        .setMessage("只影响界面显示，不会改变支付宝 UID 或切号逻辑")
        .setView(input)
        .setNegativeButton("取消", null)
        .setPositiveButton("保存") { _, _ ->
            val number = AccountOrderPolicy.parseDisplayNumber(input.text.toString())
            if (number == null) {
                ToastUtil.show(context, AccountOrderPolicy.displayNumberError())
            } else {
                onSaved(number)
                ToastUtil.show(context, AccountOrderPolicy.numberUpdatedToast())
            }
        }
        .show()
}

private fun openHostToAddAccount(activity: MiuixAccountOrderActivity, context: android.content.Context) {
    try {
        val intent = context.packageManager.getLaunchIntentForPackage(HOST_PACKAGE)
        if (intent == null) {
            ToastUtil.show(context, "未安装支付宝，无法添加账号")
            return
        }
        activity.awaitingAddReturn = true
        intent.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        )
        context.startActivity(intent)
        ToastUtil.show(context, "请在支付宝「我的-设置-账号管理」登录新账号，返回后自动刷新")
    } catch (t: Throwable) {
        ToastUtil.show(context, "打开支付宝失败：${t.message}")
    }
}
