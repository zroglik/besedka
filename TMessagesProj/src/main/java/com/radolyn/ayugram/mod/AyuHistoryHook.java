package com.radolyn.ayugram.mod;

import android.util.Pair;
import android.util.SparseArray;

import com.radolyn.ayugram.database.entities.DeletedMessageFull;
import com.radolyn.ayugram.messages.AyuMessagesController;

import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Open replacement for the closed-source history hook: mixes locally saved
 * deleted messages into the list of messages loaded by the chat screen.
 */
public class AyuHistoryHook {
    private AyuHistoryHook() {
    }

    /** @return (smallest, biggest) real message id in the list, (0, 0) if there is none */
    public static Pair<Integer, Integer> getMinAndMaxIds(List<MessageObject> messages) {
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        if (messages != null) {
            for (MessageObject obj : messages) {
                int id = obj.getId();
                if (id <= 0) {
                    continue; // local / pending messages
                }
                min = Math.min(min, id);
                max = Math.max(max, id);
            }
        }
        if (min == Integer.MAX_VALUE) {
            return new Pair<>(0, 0);
        }
        return new Pair<>(min, max);
    }

    public static void doHook(int account,
                              ArrayList<MessageObject> messArr,
                              SparseArray<MessageObject>[] messagesDict,
                              int startId,
                              int endId,
                              long dialogId,
                              int limit,
                              long topicId,
                              boolean isSecretChat) {
        if (isSecretChat || messArr == null) {
            return;
        }

        try {
            long userId = UserConfig.getInstance(account).getClientUserId();
            List<DeletedMessageFull> saved = AyuMessagesController.getInstance()
                    .getMessages(userId, dialogId, topicId, startId, endId, limit);
            if (saved == null || saved.isEmpty()) {
                return;
            }

            boolean added = false;
            for (DeletedMessageFull full : saved) {
                if (full == null || full.message == null) {
                    continue;
                }
                int id = full.message.messageId;
                if (messagesDict != null && messagesDict.length > 0 && messagesDict[0].indexOfKey(id) >= 0) {
                    continue; // already in the list (still exists on the server)
                }

                TLRPC.TL_message msg = new TLRPC.TL_message();
                AyuMessageUtils.map(full.message, msg, account);
                AyuMessageUtils.mapMedia(full.message, msg);
                msg.ayuDeleted = true;

                MessageObject obj = new MessageObject(account, msg, true, true);
                messArr.add(obj);
                if (messagesDict != null && messagesDict.length > 0) {
                    messagesDict[0].put(id, obj);
                }
                added = true;
            }

            if (added) {
                // the chat expects newest messages first
                Collections.sort(messArr, (a, b) -> Integer.compare(b.getId(), a.getId()));
            }
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }
}
