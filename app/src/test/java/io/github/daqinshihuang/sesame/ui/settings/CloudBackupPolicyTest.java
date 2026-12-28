package io.github.daqinshihuang.sesame.ui.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CloudBackupPolicyTest {

    @Test
    public void validateUrlAcceptsEmptyAndHttp() {
        assertNull(CloudBackupPolicy.validateUrl(""));
        assertNull(CloudBackupPolicy.validateUrl(null));
        assertNull(CloudBackupPolicy.validateUrl("https://dav.example.com/dav"));
        assertNull(CloudBackupPolicy.validateUrl("http://192.168.1.2:5005"));
        assertEquals("地址需以 http:// 或 https:// 开头", CloudBackupPolicy.validateUrl("dav.example.com"));
    }

    @Test
    public void timeErrorOnlyWhenEnabledAndScheduled() {
        assertNull(CloudBackupPolicy.timeError(true, true, "08:30"));
        assertEquals("定时备份时间格式应为 HH:mm，多个用逗号隔开", CloudBackupPolicy.timeError(true, true, null));
        // 未启用或不启用定时时，留空不报错
        assertNull(CloudBackupPolicy.timeError(false, true, null));
        assertNull(CloudBackupPolicy.timeError(true, false, null));
    }

    @Test
    public void keepCountErrorAllowsEmpty() {
        assertNull(CloudBackupPolicy.keepCountError(""));
        assertNull(CloudBackupPolicy.keepCountError(null));
        assertNull(CloudBackupPolicy.keepCountError("0"));
        assertNull(CloudBackupPolicy.keepCountError("7"));
        assertEquals("保留备份数量需为非负整数，留空表示不限制", CloudBackupPolicy.keepCountError("-1"));
        assertEquals("保留备份数量需为非负整数，留空表示不限制", CloudBackupPolicy.keepCountError("abc"));
    }

    @Test
    public void parseKeepCountFallsBackToZero() {
        assertEquals(0, CloudBackupPolicy.parseKeepCount(""));
        assertEquals(0, CloudBackupPolicy.parseKeepCount("abc"));
        assertEquals(0, CloudBackupPolicy.parseKeepCount("-3"));
        assertEquals(5, CloudBackupPolicy.parseKeepCount(" 5 "));
    }

    @Test
    public void connectionToast() {
        assertEquals("连接成功，目录可用", CloudBackupPolicy.connectionToast(null));
        assertEquals("连接失败：401", CloudBackupPolicy.connectionToast("401"));
    }

    @Test
    public void fullBackupToast() {
        assertEquals("已备份到 Download/backup.zip", CloudBackupPolicy.fullBackupToast("backup.zip"));
        assertEquals("备份失败，请检查文件权限", CloudBackupPolicy.fullBackupToast(null));
        assertEquals("备份失败，请检查文件权限", CloudBackupPolicy.fullBackupToast(""));
    }

    @Test
    public void recordHelpers() {
        assertFalse(CloudBackupPolicy.hasRecord(0L, "ok"));
        assertFalse(CloudBackupPolicy.hasRecord(123L, ""));
        assertFalse(CloudBackupPolicy.hasRecord(123L, null));
        assertTrue(CloudBackupPolicy.hasRecord(123L, "ok"));
        assertEquals("还没有备份记录。配置好地址后点「立即备份」，或开启定时备份。", CloudBackupPolicy.emptyRecordText());
        assertEquals("2026-12-23 10:00\n5 个文件", CloudBackupPolicy.formatRecord("2026-12-23 10:00", "5 个文件"));
    }

    @Test
    public void saveToastsUseExpectedWording() {
        assertEquals("「云端备份配置」保存失败，请检查存储权限", CloudBackupPolicy.saveFailedToast());
        assertEquals("请先填写 WebDAV 地址", CloudBackupPolicy.noUrlToast());
        assertEquals("已保存", CloudBackupPolicy.savedText());
    }

    @Test
    public void unsavedDialogWording() {
        assertEquals("保存修改？", CloudBackupPolicy.unsavedTitle());
        assertEquals("WebDAV 设置与定时时间有未保存的修改，返回前是否保存？", CloudBackupPolicy.unsavedText());
        assertEquals("保存并返回", CloudBackupPolicy.unsavedSave());
        assertEquals("不保存", CloudBackupPolicy.unsavedDiscard());
    }

    @Test
    public void remoteDirMustBeRelative() {
        assertNull(CloudBackupPolicy.remoteDirError(""));
        assertNull(CloudBackupPolicy.remoteDirError(null));
        assertNull(CloudBackupPolicy.remoteDirError("backup"));
        assertNull(CloudBackupPolicy.remoteDirError("backup/sub"));
        assertEquals("远端目录只需填相对路径（如 backup），不要填完整地址",
                CloudBackupPolicy.remoteDirError("https://dav.example.com/dav/backup"));
        assertEquals("远端目录只需填相对路径（如 backup），不要填完整地址",
                CloudBackupPolicy.remoteDirError("  HTTP://dav.example.com/backup "));
    }

    @Test
    public void dirUnavailableMessageExplainsStatus() {
        assertEquals("远端「备份」不可用（HTTP 404）：目录不存在，请先在 WebDAV 里手动创建该目录",
                CloudBackupPolicy.dirUnavailableMessage("备份", 404));
        assertEquals("远端根目录不可用（HTTP 403）：账号没有该目录的写权限",
                CloudBackupPolicy.dirUnavailableMessage("", 403));
        assertEquals("远端「a」不可用（HTTP 405）：服务器不允许自动创建目录，请先手动创建",
                CloudBackupPolicy.dirUnavailableMessage("a", 405));
    }

    @Test
    public void uploadFailedMessageKeepsCodeAndHint() {
        assertEquals("上传失败：404（远端目录不存在或路径被服务端拒绝）", CloudBackupPolicy.uploadFailedMessage(404));
        assertEquals("上传失败：409（上级目录不存在）", CloudBackupPolicy.uploadFailedMessage(409));
        assertEquals("上传失败：507（云端空间不足）", CloudBackupPolicy.uploadFailedMessage(507));
    }
}
