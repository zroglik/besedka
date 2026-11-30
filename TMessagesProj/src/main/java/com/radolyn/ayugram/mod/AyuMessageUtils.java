package com.radolyn.ayugram.mod;

import android.text.TextUtils;

import com.radolyn.ayugram.AyuConstants;
import com.radolyn.ayugram.database.entities.AyuMessageBase;
import com.radolyn.ayugram.messages.AyuMessagesController;
import com.radolyn.ayugram.messages.AyuSavePreferences;

import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;

/**
 * Open replacement for the closed-source mapper: converts TLRPC messages to the
 * Room entities (and back) used for saved deleted messages and edit history.
 */
public class AyuMessageUtils {
    private AyuMessageUtils() {
    }

    // ---------- message -> entity ----------

    public static void map(AyuSavePreferences prefs, AyuMessageBase e) {
        TLRPC.Message msg = prefs.getMessage();
        if (msg == null) {
            return;
        }

        e.userId = prefs.getUserId();
        e.dialogId = prefs.getDialogId();
        e.topicId = prefs.getTopicId();
        e.messageId = prefs.getMessageId();
        e.entityCreateDate = prefs.getRequestCatchTime();

        e.groupedId = msg.grouped_id;
        e.peerId = msg.peer_id != null ? MessageObject.getPeerId(msg.peer_id) : 0;
        e.fromId = msg.from_id != null ? MessageObject.getPeerId(msg.from_id) : 0;
        e.date = msg.date;
        e.flags = msg.flags;
        e.editDate = msg.edit_date;
        e.views = msg.views;

        if (msg.fwd_from != null) {
            e.fwdFlags = msg.fwd_from.flags;
            e.fwdFromId = msg.fwd_from.from_id != null ? MessageObject.getPeerId(msg.fwd_from.from_id) : 0;
            e.fwdName = msg.fwd_from.from_name;
            e.fwdDate = msg.fwd_from.date;
            e.fwdPostAuthor = msg.fwd_from.post_author;
        }

        if (msg.reply_to != null) {
            e.replyFlags = msg.reply_to.flags;
            e.replyMessageId = msg.reply_to.reply_to_msg_id;
            e.replyPeerId = msg.reply_to.reply_to_peer_id != null ? MessageObject.getPeerId(msg.reply_to.reply_to_peer_id) : 0;
            e.replyTopId = msg.reply_to.reply_to_top_id;
            e.replyForumTopic = msg.reply_to.forum_topic;
        }

        e.text = msg.message;
        e.textEntities = writeEntities(msg.entities);
    }

    public static void mapMedia(AyuSavePreferences prefs, AyuMessageBase e, boolean saveFile) {
        TLRPC.Message msg = prefs.getMessage();
        e.documentType = AyuConstants.DOCUMENT_TYPE_NONE;
        if (msg == null || msg.media == null || msg.media instanceof TLRPC.TL_messageMediaEmpty) {
            return;
        }

        try {
            // keep the whole media object: it is enough to show the message again
            SerializedData data = new SerializedData();
            msg.media.serializeToStream(data);
            e.documentSerialized = data.toByteArray();
        } catch (Throwable t) {
            FileLog.e(t);
            return;
        }

        if (msg.media.photo != null) {
            e.documentType = AyuConstants.DOCUMENT_TYPE_PHOTO;
        } else if (msg.media.document != null) {
            e.mimeType = msg.media.document.mime_type;
            e.documentType = MessageObject.isStickerDocument(msg.media.document)
                    ? AyuConstants.DOCUMENT_TYPE_STICKER
                    : AyuConstants.DOCUMENT_TYPE_FILE;
        } else {
            return;
        }

        if (!saveFile) {
            return;
        }

        try {
            File src = FileLoader.getInstance(prefsAccount(prefs)).getPathToMessage(msg);
            if (src == null || !src.exists()) {
                return;
            }
            File dir = AyuMessagesController.attachmentsPath;
            if (!dir.exists()) {
                dir.mkdirs();
            }
            String name = src.getName();
            File dst = new File(dir, prefs.getDialogId() + "_" + prefs.getMessageId() + "_" + System.currentTimeMillis() + "_" + name);
            copy(src, dst);
            e.mediaPath = dst.getAbsolutePath();
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }

    // ---------- entity -> message ----------

    public static void map(AyuMessageBase e, TLRPC.Message msg, int account) {
        msg.id = e.messageId;
        msg.dialog_id = e.dialogId;
        msg.date = e.date;
        msg.flags = e.flags;
        msg.edit_date = e.editDate;
        msg.views = e.views;
        msg.grouped_id = e.groupedId;
        msg.out = e.fromId != 0 && e.fromId == e.userId;
        msg.unread = false;

        MessagesController controller = MessagesController.getInstance(account);
        msg.peer_id = e.peerId != 0 ? controller.getPeer(e.peerId) : controller.getPeer(e.dialogId);
        msg.from_id = e.fromId != 0 ? controller.getPeer(e.fromId) : null;

        msg.message = e.text == null ? "" : e.text;
        msg.entities = readEntities(e.textEntities);

        if (e.fwdFromId != 0 || !TextUtils.isEmpty(e.fwdName)) {
            TLRPC.TL_messageFwdHeader fwd = new TLRPC.TL_messageFwdHeader();
            fwd.flags = e.fwdFlags;
            fwd.from_id = e.fwdFromId != 0 ? controller.getPeer(e.fwdFromId) : null;
            fwd.from_name = e.fwdName;
            fwd.date = e.fwdDate;
            fwd.post_author = e.fwdPostAuthor;
            msg.fwd_from = fwd;
        }

        if (e.replyMessageId != 0 || e.replyTopId != 0) {
            TLRPC.TL_messageReplyHeader reply = new TLRPC.TL_messageReplyHeader();
            reply.flags = e.replyFlags;
            reply.reply_to_msg_id = e.replyMessageId;
            reply.reply_to_peer_id = e.replyPeerId != 0 ? controller.getPeer(e.replyPeerId) : null;
            reply.reply_to_top_id = e.replyTopId;
            reply.forum_topic = e.replyForumTopic;
            msg.reply_to = reply;
        }
    }

    public static void mapMedia(AyuMessageBase e, TLRPC.Message msg) {
        msg.media = new TLRPC.TL_messageMediaEmpty();
        if (e.documentType == AyuConstants.DOCUMENT_TYPE_NONE || e.documentSerialized == null || e.documentSerialized.length == 0) {
            return;
        }

        try {
            SerializedData data = new SerializedData(e.documentSerialized);
            TLRPC.MessageMedia media = TLRPC.MessageMedia.TLdeserialize(data, data.readInt32(false), false);
            if (media != null) {
                msg.media = media;
                msg.flags |= 512;
            }
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }

    // ---------- helpers ----------

    private static int prefsAccount(AyuSavePreferences prefs) {
        return prefs.getAccountId();
    }

    private static byte[] writeEntities(ArrayList<TLRPC.MessageEntity> entities) {
        if (entities == null || entities.isEmpty()) {
            return null;
        }
        try {
            SerializedData data = new SerializedData();
            data.writeInt32(entities.size());
            for (TLRPC.MessageEntity entity : entities) {
                entity.serializeToStream(data);
            }
            return data.toByteArray();
        } catch (Throwable t) {
            FileLog.e(t);
            return null;
        }
    }

    private static ArrayList<TLRPC.MessageEntity> readEntities(byte[] bytes) {
        ArrayList<TLRPC.MessageEntity> result = new ArrayList<>();
        if (bytes == null || bytes.length == 0) {
            return result;
        }
        try {
            SerializedData data = new SerializedData(bytes);
            int count = data.readInt32(false);
            for (int i = 0; i < count; i++) {
                TLRPC.MessageEntity entity = TLRPC.MessageEntity.TLdeserialize(data, data.readInt32(false), false);
                if (entity == null) {
                    break;
                }
                result.add(entity);
            }
        } catch (Throwable t) {
            FileLog.e(t);
        }
        return result;
    }

    private static void copy(File src, File dst) throws Exception {
        try (InputStream in = new FileInputStream(src); OutputStream out = new FileOutputStream(dst)) {
            byte[] buffer = new byte[16 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
        }
    }
}
