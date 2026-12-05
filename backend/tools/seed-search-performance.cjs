// Deterministic synthetic data ONLY in an empty, explicitly allowlisted performance database.
// Metadata includes one image per product; HTTP measurements exclude image file downloads.
const fs=require('node:fs'),cp=require('node:child_process'),assert=require('node:assert/strict');
const db=process.env.PERF_DATABASE,client=process.env.PERF_MYSQL_DEFAULTS_FILE;
assert.ok(['round3_perf','round3_p0_perf'].includes(db)&&client,'Explicit isolated performance database and private client config required');
const sql=input=>cp.execFileSync('mysql',[`--defaults-file=${client}`,`--database=${db}`,'--batch','--raw'],{input,encoding:'utf8',maxBuffer:8*1024*1024});
const empty=sql('SELECT DATABASE(),(SELECT COUNT(*) FROM users),(SELECT COUNT(*) FROM products),(SELECT COUNT(*) FROM uploaded_files),(SELECT COUNT(*) FROM product_images);').trim().split('\n')[1];
assert.equal(empty,db+'\t0\t0\t0\t0','Refusing to modify an existing dataset; no DELETE or TRUNCATE is used');
sql('INSERT INTO users(id,username,email,password_hash,nickname,role,enabled,created_at,updated_at) VALUES '+Array.from({length:100},(_,i)=>`(${i+1},'perf_${i+1}','perf_${i+1}@example.test','!benchmark-no-login','性能卖家${i+1}','USER',${(i+1)%10?1:0},'2026-01-01','2026-01-01')`).join(','));
for(let batch=0;batch<100;batch++){
 const items=Array.from({length:500},(_,j)=>batch*500+j+1);
 const products=items.map(i=>{const n=i-1;return `(${i},${n%100+1},${n%10+1},'性能商品${n}','${n%17===0?'阅读灯':'常规描述'}',${(n*7919%200000)/100},'${['NEW','LIKE_NEW','GOOD','USED'][n%4]}','公共交接点','${n%5===0?'OFF_SHELF':'ON_SALE'}',${n%29===0?1:0},0,TIMESTAMPADD(SECOND,${n},'2026-01-01'),TIMESTAMPADD(SECOND,${n},'2026-01-01'))`;}).join(',');
 const files=items.map(i=>`(${i},${(i-1)%100+1},'perf-${i}.png','image/png',68,0,'2026-01-01')`).join(',');
 sql(`START TRANSACTION; INSERT INTO uploaded_files(id,owner_id,storage_key,content_type,byte_size,deleted,created_at) VALUES ${files}; INSERT INTO products(id,seller_id,category_id,title,description,price,item_condition,location,status,deleted,version,created_at,updated_at) VALUES ${products}; INSERT INTO product_images(product_id,file_id,sort_order) VALUES ${items.map(i=>`(${i},${i},0)`).join(',')}; COMMIT;`);
}
sql('ANALYZE TABLE products,users,product_images;');
console.log(sql("SELECT COUNT(*) products,COUNT(DISTINCT seller_id) sellers,SUM(status='ON_SALE' AND deleted=0) on_sale_non_deleted FROM products; SELECT COUNT(*) disabled_sellers FROM users WHERE enabled=0; SELECT COUNT(*) images FROM product_images;"));
