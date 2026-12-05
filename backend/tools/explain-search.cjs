// Read captured Hibernate SELECTs; EXPLAIN only, no DDL or index changes.
const fs=require('node:fs'),cp=require('node:child_process'),path=require('node:path'),assert=require('node:assert/strict');
const db=process.env.PERF_DATABASE,client=process.env.PERF_MYSQL_DEFAULTS_FILE,out=process.env.PERF_OUTPUT_DIR;
assert.ok(['round3_perf','round3_p0_perf'].includes(db)&&client&&out&&process.env.PERF_SQL_LOG,'Explicit isolated measurement configuration required');
const bytes=fs.readFileSync(process.env.PERF_SQL_LOG),log=bytes.toString(bytes[0]===255?'utf16le':'utf8');
const statements=log.split(/\r?\n/).filter(l=>l.startsWith('Hibernate: select')).map(l=>l.slice(11));
const sql=input=>cp.execFileSync('mysql',[`--defaults-file=${client}`,`--database=${db}`,'--batch','--raw'],{input,encoding:'utf8',maxBuffer:8*1024*1024});
const latest=statements.find(s=>s.includes('order by p1_0.created_at'));
const price=statements.find(s=>s.includes('order by p1_0.price,p1_0.id'));
const combination=statements.find(s=>s.includes('lower(p1_0.title)')&&s.includes('order by'));
const defs={latest:[latest,["'ON_SALE'",'true','0','20']],price:[price,["'ON_SALE'",'true','50','300','0','20']],combination:[combination,["'ON_SALE'",'true',"'%阅读灯%'","'%阅读灯%'",'3','50','1500',"'GOOD'",'0','20']],deepPage:[latest,["'ON_SALE'",'true','1980','20']]};
const queries={};for(const [name,[template,values]] of Object.entries(defs)){assert.ok(template,name);let i=0;queries[name]=template.replace(/\?/g,()=>values[i++]);assert.equal(i,values.length);queries[name+'Count']='select count(p1_0.id)'+queries[name].slice(queries[name].indexOf(' from '),queries[name].indexOf(' order by '));}
fs.mkdirSync(out,{recursive:true});fs.writeFileSync(path.join(out,'generated-search-sql.json'),JSON.stringify(queries,null,2));
fs.writeFileSync(path.join(out,'search-explain.txt'),Object.entries(queries).map(([name,q])=>name+'\n'+sql('EXPLAIN '+q+'; EXPLAIN ANALYZE '+q)).join('\n'));
const counts={};for(const s of statements){let kind=s.startsWith('select count(p1_0.id)')?'productCount':s.includes(' from products ')?'productPage':s.includes(' from categories ')?'categories':s.includes(' from users ')?'sellers':s.includes(' from product_images ')?'images':'other';counts[kind]=(counts[kind]||0)+1;}
fs.writeFileSync(path.join(out,'search-sql-counts.json'),JSON.stringify({totalStatements:statements.length,counts,note:'500 complete requests: 480 timed + 20 warmups; each request pages first then count and three batched associations. No other perf traffic.'},null,2));
console.log(JSON.stringify(counts));
