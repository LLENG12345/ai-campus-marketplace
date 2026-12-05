-- READ ONLY. Select the intended schema with mysql --database=...; never selects a database itself.
-- Run after applying 001-006. Counts describe one consistent snapshot, not transient uncommitted states.
SET TRANSACTION ISOLATION LEVEL REPEATABLE READ;
START TRANSACTION READ ONLY;
SELECT DATABASE() AS inspected_database, VERSION() AS mysql_version, UTC_TIMESTAMP(6) AS inspected_at_utc;

SELECT 'reserved_requires_one_matching_accepted' AS issue, COUNT(*) AS violations FROM products p
 WHERE p.status='RESERVED' AND (p.deleted=1 OR p.reserved_trade_id IS NULL
 OR (SELECT COUNT(*) FROM trades t WHERE t.product_id=p.id AND t.status='ACCEPTED')<>1
 OR NOT EXISTS(SELECT 1 FROM trades t WHERE t.id=p.reserved_trade_id AND t.product_id=p.id AND t.status='ACCEPTED'))
UNION ALL SELECT 'accepted_requires_matching_reserved',COUNT(*) FROM trades t JOIN products p ON p.id=t.product_id
 WHERE t.status='ACCEPTED' AND (p.deleted=1 OR p.status<>'RESERVED' OR NOT(p.reserved_trade_id<=>t.id))
UNION ALL SELECT 'blocked_has_active_trade',COUNT(*) FROM products p JOIN trades t ON t.product_id=p.id
 WHERE p.status='BLOCKED' AND t.status IN ('PENDING','ACCEPTED')
UNION ALL SELECT 'blocked_keeps_reservation',COUNT(*) FROM products WHERE status='BLOCKED' AND reserved_trade_id IS NOT NULL
UNION ALL SELECT 'sold_requires_one_completed_trade',COUNT(*) FROM products p
 WHERE p.status='SOLD' AND (SELECT COUNT(*) FROM trades t WHERE t.product_id=p.id AND t.status='COMPLETED')<>1
UNION ALL SELECT 'completed_requires_sold',COUNT(*) FROM trades t JOIN products p ON p.id=t.product_id
 WHERE t.status='COMPLETED' AND (p.status<>'SOLD' OR p.deleted=1 OR p.reserved_trade_id IS NOT NULL)
UNION ALL SELECT 'pending_requires_available_product',COUNT(*) FROM trades t JOIN products p ON p.id=t.product_id
 WHERE t.status='PENDING' AND (p.status<>'ON_SALE' OR p.deleted=1 OR p.reserved_trade_id IS NOT NULL)
UNION ALL SELECT 'trade_seller_mismatch_or_self_purchase',COUNT(*) FROM trades t JOIN products p ON p.id=t.product_id
 WHERE t.seller_id<>p.seller_id OR t.buyer_id=t.seller_id
UNION ALL SELECT 'duplicate_active_buyer',COUNT(*) FROM
 (SELECT product_id,buyer_id FROM trades WHERE status IN ('PENDING','ACCEPTED') GROUP BY product_id,buyer_id HAVING COUNT(*)>1) duplicates
UNION ALL SELECT 'multiple_accepted_per_product',COUNT(*) FROM
 (SELECT product_id FROM trades WHERE status='ACCEPTED' GROUP BY product_id HAVING COUNT(*)>1) duplicates
UNION ALL SELECT 'invalid_reservation_status',COUNT(*) FROM products WHERE reserved_trade_id IS NOT NULL AND status NOT IN ('RESERVED','BLOCKED')
UNION ALL SELECT 'missing_or_duplicate_initial_history',COUNT(*) FROM trades t
 WHERE (SELECT COUNT(*) FROM trade_status_history h WHERE h.trade_id=t.id AND h.from_status IS NULL)<>1
 OR NOT EXISTS(SELECT 1 FROM trade_status_history h WHERE h.trade_id=t.id AND h.from_status IS NULL AND h.to_status='PENDING' AND h.actor_id=t.buyer_id AND h.reason_code='APPLIED')
UNION ALL SELECT 'latest_history_differs_from_trade',COUNT(*) FROM trades t LEFT JOIN trade_status_history h
 ON h.id=(SELECT MAX(h2.id) FROM trade_status_history h2 WHERE h2.trade_id=t.id)
 WHERE h.id IS NULL OR h.to_status<>t.status OR h.reason_code<>t.reason_code OR h.reason<>t.reason
UNION ALL SELECT 'history_chain_broken',COUNT(*) FROM
 (SELECT from_status,LAG(to_status) OVER(PARTITION BY trade_id ORDER BY id) previous_status,
 ROW_NUMBER() OVER(PARTITION BY trade_id ORDER BY id) step FROM trade_status_history) chain
 WHERE (step=1 AND from_status IS NOT NULL) OR (step>1 AND NOT(from_status<=>previous_status))
UNION ALL SELECT 'illegal_history_transition',COUNT(*) FROM trade_status_history
 WHERE COALESCE(((from_status IS NULL AND to_status='PENDING')
 OR (from_status='PENDING' AND to_status IN ('ACCEPTED','REJECTED','CANCELLED'))
 OR (from_status='ACCEPTED' AND to_status IN ('CANCELLED','COMPLETED'))),FALSE)=FALSE
UNION ALL SELECT 'orphan_trade_product',COUNT(*) FROM trades t LEFT JOIN products p ON p.id=t.product_id WHERE p.id IS NULL
UNION ALL SELECT 'orphan_trade_buyer',COUNT(*) FROM trades t LEFT JOIN users u ON u.id=t.buyer_id WHERE u.id IS NULL
UNION ALL SELECT 'orphan_trade_seller',COUNT(*) FROM trades t LEFT JOIN users u ON u.id=t.seller_id WHERE u.id IS NULL
UNION ALL SELECT 'orphan_trade_history',COUNT(*) FROM trade_status_history h LEFT JOIN trades t ON t.id=h.trade_id WHERE t.id IS NULL
UNION ALL SELECT 'orphan_history_actor',COUNT(*) FROM trade_status_history h LEFT JOIN users u ON u.id=h.actor_id WHERE u.id IS NULL
UNION ALL SELECT 'orphan_product_seller',COUNT(*) FROM products p LEFT JOIN users u ON u.id=p.seller_id WHERE u.id IS NULL
UNION ALL SELECT 'orphan_product_category',COUNT(*) FROM products p LEFT JOIN categories c ON c.id=p.category_id WHERE c.id IS NULL
UNION ALL SELECT 'orphan_favorite_product',COUNT(*) FROM favorites f LEFT JOIN products p ON p.id=f.product_id WHERE p.id IS NULL
UNION ALL SELECT 'orphan_favorite_user',COUNT(*) FROM favorites f LEFT JOIN users u ON u.id=f.user_id WHERE u.id IS NULL
UNION ALL SELECT 'orphan_product_image',COUNT(*) FROM product_images i LEFT JOIN products p ON p.id=i.product_id WHERE p.id IS NULL
UNION ALL SELECT 'orphan_image_file',COUNT(*) FROM product_images i LEFT JOIN uploaded_files f ON f.id=i.file_id WHERE f.id IS NULL
UNION ALL SELECT 'image_owned_by_another_seller',COUNT(*) FROM product_images i JOIN uploaded_files f ON f.id=i.file_id JOIN products p ON p.id=i.product_id WHERE f.owner_id<>p.seller_id
UNION ALL SELECT 'orphan_audit_admin',COUNT(*) FROM admin_operation_logs l LEFT JOIN users u ON u.id=l.admin_id WHERE u.id IS NULL
UNION ALL SELECT 'orphan_file_owner',COUNT(*) FROM uploaded_files f LEFT JOIN users u ON u.id=f.owner_id WHERE u.id IS NULL
UNION ALL SELECT 'orphan_avatar_file',COUNT(*) FROM users u LEFT JOIN uploaded_files f ON f.id=u.avatar_file_id WHERE u.avatar_file_id IS NOT NULL AND f.id IS NULL
UNION ALL SELECT 'avatar_owner_or_deleted_file',COUNT(*) FROM users u JOIN uploaded_files f ON f.id=u.avatar_file_id WHERE f.owner_id<>u.id OR f.deleted=1
UNION ALL SELECT 'product_references_deleted_image',COUNT(*) FROM product_images i JOIN uploaded_files f ON f.id=i.file_id WHERE f.deleted=1
UNION ALL SELECT 'orphan_conversation_participant',COUNT(*) FROM private_conversations c LEFT JOIN users l ON l.id=c.low_user_id LEFT JOIN users h ON h.id=c.high_user_id WHERE l.id IS NULL OR h.id IS NULL
UNION ALL SELECT 'orphan_message_conversation_or_sender',COUNT(*) FROM private_messages m LEFT JOIN private_conversations c ON c.id=m.conversation_id LEFT JOIN users u ON u.id=m.sender_id WHERE c.id IS NULL OR u.id IS NULL
UNION ALL SELECT 'message_sender_not_a_participant',COUNT(*) FROM private_messages m JOIN private_conversations c ON c.id=m.conversation_id WHERE m.sender_id NOT IN (c.low_user_id,c.high_user_id)
UNION ALL SELECT 'invalid_conversation_last_message',COUNT(*) FROM private_conversations c WHERE c.last_message_id IS NOT NULL AND NOT EXISTS(SELECT 1 FROM private_messages m WHERE m.id=c.last_message_id AND m.conversation_id=c.id)
UNION ALL SELECT 'invalid_conversation_read_cursor',COUNT(*) FROM private_conversations c WHERE (c.low_read_id<>0 AND NOT EXISTS(SELECT 1 FROM private_messages m WHERE m.id=c.low_read_id AND m.conversation_id=c.id)) OR (c.high_read_id<>0 AND NOT EXISTS(SELECT 1 FROM private_messages m WHERE m.id=c.high_read_id AND m.conversation_id=c.id));

-- Necessary identifiers only; no password hashes, contacts or message contents.
SELECT p.id,p.title,p.status,p.reserved_trade_id,p.deleted,p.created_at,p.updated_at,
 (SELECT COUNT(*) FROM trades t WHERE t.product_id=p.id) AS trade_count
 FROM products p WHERE (p.status='RESERVED' AND (p.reserved_trade_id IS NULL OR NOT EXISTS
 (SELECT 1 FROM trades t WHERE t.id=p.reserved_trade_id AND t.product_id=p.id AND t.status='ACCEPTED')))
 OR (p.status='SOLD' AND NOT EXISTS(SELECT 1 FROM trades t WHERE t.product_id=p.id AND t.status='COMPLETED')) ORDER BY p.id;
COMMIT;
