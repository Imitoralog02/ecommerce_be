import fs from 'node:fs';
import path from 'node:path';
import http from 'node:http';
import net from 'node:net';
import crypto from 'node:crypto';
import {spawn,spawnSync} from 'node:child_process';
import {fileURLToPath} from 'node:url';
const repository=path.resolve(path.dirname(fileURLToPath(import.meta.url)),'../..');
const parent=path.join(repository,'.local-runtime','checkout-resilience')+path.sep;
const stopping=process.argv[2]==='stop';
const root=path.resolve(process.argv[stopping?3:2]??'');
if(!root.toLowerCase().startsWith(parent.toLowerCase()))throw Error('QA root must be an owned checkout-resilience child');
const owner=JSON.parse(fs.readFileSync(path.join(root,'owner.json'),'utf8').replace(/^\uFEFF/,''));
if(path.resolve(owner.repository)!==repository||path.basename(root)!==owner.id||!/^[a-f0-9]{32}$/.test(owner.id))throw Error('QA root ownership differs');
if(stopping){
  const definitions=JSON.parse(fs.readFileSync(path.join(root,'defines.private.json'),'utf8'));
  if(definitions.E2E_RUN_ID!==owner.id)throw Error('QA definitions ownership differs');
  const response=await fetch('http://127.0.0.1:18180/__qa/control',{method:'POST',headers:{'x-qa-key':definitions.E2E_CONTROL_KEY,'content-type':'application/json'},body:JSON.stringify({action:'stop'}),signal:AbortSignal.timeout(10000)});
  if(!response.ok)throw Error('Owned QA shutdown refused');
  console.log('Owned QA shutdown requested; wait for stack cleanup receipt.');
  process.exit(0);
}
const resources={owner:owner.id,containers:[],processes:[]},children=[],logs=[];
const save=()=>fs.writeFileSync(path.join(root,'stack-resources.private.json'),JSON.stringify(resources,null,2));
const sleep=ms=>new Promise(resolve=>setTimeout(resolve,ms));
const safeEnv=()=>Object.fromEntries(Object.entries(process.env).filter(([k])=>/^(PATH|SystemRoot|SystemDrive|TEMP|TMP|USERPROFILE|HOMEDRIVE|HOMEPATH|COMSPEC|PATHEXT|ProgramFiles|ProgramFiles\(x86\)|APPDATA|LOCALAPPDATA)$/i.test(k)));
function docker(args,input,extra={}){const r=spawnSync('docker',args,{cwd:root,input,env:{...safeEnv(),...extra},encoding:'utf8',windowsHide:true,timeout:60000,maxBuffer:4*1024*1024});if(r.status!==0)throw Error('Owned QA docker operation failed: '+args[0]);return r.stdout.trim();}
function create(kind,image,args,env={}){const name='neora-checkout-'+kind+'-'+owner.id.slice(0,10);const id=docker(['create','--name',name,'--label','neora.checkout.qa='+owner.id,...args,image],undefined,env);if(!/^[a-f0-9]{64}$/.test(id))throw Error('Invalid QA container id');const entry={kind,name,id};resources.containers.push(entry);save();docker(['start',id]);return entry;}
async function until(check,label,attempts=100){for(let i=0;i<attempts;i++){try{const value=await check();if(value)return value;}catch{}await sleep(500);}throw Error('QA readiness timeout: '+label);}
async function free(port){await new Promise((resolve,reject)=>{const s=net.createServer();s.once('error',reject);s.listen(port,'127.0.0.1',()=>s.close(resolve));});}
const portOf=(id,port)=>{const value=docker(['port',id,port+'/tcp']);const match=/^127\.0\.0\.1:(\d+)$/.exec(value);if(!match)throw Error('QA endpoint must be loopback only');return Number(match[1]);};
const password=crypto.randomBytes(24).toString('hex'),jwt=crypto.randomBytes(48).toString('hex');
let pg,redis,kafka,server,fixture;
const java=process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin/java.exe'):'java.exe';
const controlKey=crypto.randomBytes(24).toString('hex');
const stats={mode:'pass',posts:0,forwarded:0,droppedBefore:0,droppedAfter:0,heldAfter:0,duplicates:[]};
function sql(database,statement){if(!/^neora_qa_(auth|catalog|order|customer|notification)$/.test(database))throw Error('Unsafe fixture database');return docker(['exec','-i',pg.id,'psql','-X','-q','-At','-v','ON_ERROR_STOP=1','-U','neora_checkout_qa','-d',database],statement);}
async function api(route,{method='GET',body,token}={}){const r=await fetch('http://127.0.0.1:18080/api/v1'+route,{method,headers:{'Content-Type':'application/json',...(token?{Authorization:'Bearer '+token}:{})},body:body?JSON.stringify(body):undefined,signal:AbortSignal.timeout(10000)});const data=await r.json();if(!r.ok)throw Error('QA fixture API refused '+route+' status '+r.status);return data;}
function state(){return {stats,orders:JSON.parse(sql('neora_qa_order',"SELECT coalesce(json_agg(r ORDER BY created_at),'[]') FROM (SELECT id,status,inventory_state,cart_cleared_at,created_at,total FROM ordering.orders WHERE status<>'ABANDONED') r"))};}
let stop;const stopped=new Promise(resolve=>stop=resolve);
try{
  for(const port of [...Array.from({length:7},(_,i)=>18080+i),18180,19092])await free(port);
  pg=create('pg','postgres:17',['--tmpfs','/var/lib/postgresql/data:rw,size=512m','-p','127.0.0.1::5432','-e','POSTGRES_USER=neora_checkout_qa','-e','POSTGRES_DB=postgres','-e','POSTGRES_PASSWORD'],{POSTGRES_PASSWORD:password});
  // Persistence is confined to tmpfs/owned container writable layers; no dev volumes.
  const redisName='neora-checkout-redis-'+owner.id.slice(0,10);
  const redisId=docker(['create','--name',redisName,'--label','neora.checkout.qa='+owner.id,'--tmpfs','/data:rw,size=64m','-p','127.0.0.1::6379','redis:7.4-alpine','redis-server','--appendonly','no','--save','']);
  redis={kind:'redis',name:redisName,id:redisId};resources.containers.push(redis);save();docker(['start',redisId]);
  const kafkaEnv={KAFKA_NODE_ID:'1',KAFKA_PROCESS_ROLES:'broker,controller',KAFKA_LISTENERS:'PLAINTEXT://:9092,CONTROLLER://:9093',KAFKA_ADVERTISED_LISTENERS:'PLAINTEXT://127.0.0.1:19092',KAFKA_CONTROLLER_LISTENER_NAMES:'CONTROLLER',KAFKA_LISTENER_SECURITY_PROTOCOL_MAP:'CONTROLLER:PLAINTEXT,PLAINTEXT:PLAINTEXT',KAFKA_CONTROLLER_QUORUM_VOTERS:'1@localhost:9093',KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR:'1',KAFKA_TRANSACTION_STATE_LOG_REPLICATION_FACTOR:'1',KAFKA_TRANSACTION_STATE_LOG_MIN_ISR:'1',KAFKA_GROUP_INITIAL_REBALANCE_DELAY_MS:'0',KAFKA_HEAP_OPTS:'-Xms128m -Xmx384m'};
  kafka=create('kafka','apache/kafka:3.9.0',['-p','127.0.0.1:19092:9092',...Object.keys(kafkaEnv).flatMap(k=>['-e',k])],kafkaEnv);
  await until(()=>docker(['exec',pg.id,'pg_isready','-U','neora_checkout_qa','-d','postgres']).includes('accepting connections'),'PostgreSQL');
  docker(['exec','-i',pg.id,'psql','-X','-q','-v','ON_ERROR_STOP=1','-U','neora_checkout_qa','-d','postgres'],['auth','catalog','order','customer','notification'].map(s=>'CREATE DATABASE neora_qa_'+s+';').join('\n'));
  await until(()=>new Promise(resolve=>{const socket=net.connect(19092,'127.0.0.1');socket.setTimeout(1500);socket.once('connect',()=>{socket.destroy();resolve(true);});socket.once('error',()=>resolve(false));socket.once('timeout',()=>{socket.destroy();resolve(false);});}),'Kafka TCP',80);
  const env={...safeEnv(),SPRING_PROFILES_ACTIVE:'dev',JWT_SECRET:jwt,PASSWORD_RESET_SECRET:jwt,INTERNAL_API_KEY:crypto.randomBytes(40).toString('hex'),POSTGRES_PASSWORD:password,REDIS_HOST:'127.0.0.1',REDIS_PORT:String(portOf(redis.id,6379)),KAFKA_BOOTSTRAP_SERVERS:'127.0.0.1:19092',ORDER_TOPIC:'checkout.qa.'+owner.id,AUTH_RATE_NAMESPACE:'checkout:qa:'+owner.id,AUTH_CLEANUP_ENABLED:'false',JWT_TTL:'PT30M',CATALOG_DEMO_SEED:'true',INVENTORY_DEMO_SEED_QUANTITY:'20',PROMOTION_DEMO_SEED:'false',FLASH_SALE_DEMO_SEED:'false',NEORA_CHATBOT_ENABLED:'false',ORDER_INVENTORY_POLL_MS:'300',ORDER_OUTBOX_POLL_MS:'300',MAIL_HOST:'127.0.0.1',MAIL_PORT:'1',SERVER_ADDRESS:'127.0.0.1',SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE:'3'};
  env.MANAGEMENT_HEALTH_MAIL_ENABLED='false';
  const pgPort=portOf(pg.id,5432),services=['gateway','auth','catalog','cart','order','notification','customer'];
  for(let i=0;i<services.length;i++){const service=services[i];env[service.toUpperCase()+'_URL']='http://127.0.0.1:'+(18080+i);if(['auth','catalog','order','notification','customer'].includes(service)){env[service.toUpperCase()+'_DB_URL']='jdbc:postgresql://127.0.0.1:'+pgPort+'/neora_qa_'+service;env[service.toUpperCase()+'_DB_USERNAME']='neora_checkout_qa';env[service.toUpperCase()+'_DB_PASSWORD']=password;}}
  for(let i=1;i<services.length;i++){
    const service=services[i],jar=path.join(root,'backend',service+'-service','build','libs',service+'-service-0.1.0-SNAPSHOT.jar');
    const log=fs.openSync(path.join(root,service+'.private.log'),'w');logs.push(log);
    const child=spawn(java,['-Xms32m','-Xmx160m','-XX:MaxMetaspaceSize=160m','-XX:ReservedCodeCacheSize=64m','-jar',jar],{cwd:root,env:{...env,PORT:String(18080+i)},stdio:['ignore',log,log],windowsHide:true});children.push(child);resources.processes.push({service,pid:child.pid});save();
    await until(async()=>{const r=await fetch('http://127.0.0.1:'+(18080+i)+'/actuator/health',{signal:AbortSignal.timeout(2000)});return r.ok&&(await r.json()).status==='UP';},service,120);
    console.log('QA service ready: '+service);
  }
  const gatewayLog=fs.openSync(path.join(root,'gateway.private.log'),'w');logs.push(gatewayLog);
  const gateway=spawn(java,['-Xms32m','-Xmx160m','-XX:MaxMetaspaceSize=160m','-XX:ReservedCodeCacheSize=64m','-jar',path.join(root,'backend/gateway-service/build/libs/gateway-service-0.1.0-SNAPSHOT.jar')],{cwd:root,env:{...env,PORT:'18080'},stdio:['ignore',gatewayLog,gatewayLog],windowsHide:true});children.push(gateway);resources.processes.push({service:'gateway',pid:gateway.pid});save();
  await until(async()=>{const r=await fetch('http://127.0.0.1:18080/actuator/health');return r.ok;},'gateway',120);
  const email='checkout.qa.'+owner.id.slice(0,12)+'@example.test',buyerPassword=crypto.randomBytes(16).toString('hex');
  fixture=await api('/auth/register',{method:'POST',body:{email,password:buyerPassword,fullName:'Isolated Checkout QA',phone:'0900000000'}});
  if(!/^[A-Za-z0-9_-]+$/.test(fixture.user.id))throw Error('Unexpected fixture user id');
  await api('/addresses',{method:'POST',token:fixture.accessToken,body:{recipientName:'QA isolated',phoneNumber:'0900000000',streetAddress:'1 QA fixture',ward:'QA',district:'QA',city:'QA',label:'Nhà',isDefault:true}});
  fs.writeFileSync(path.join(root,'defines.private.json'),JSON.stringify({APP_ENV:'dev',API_BASE_URL:'http://10.0.2.2:18180/api/v1',E2E_CHECKOUT_RESILIENCE:true,E2E_RUN_ID:owner.id,E2E_BUYER_EMAIL:email,E2E_BUYER_PASSWORD:buyerPassword,E2E_CONTROL_KEY:controlKey,E2E_PRODUCT_ID:'prod_dress_wrap'}));
  server=http.createServer(async(req,res)=>{
    try{
      const chunks=[];for await(const chunk of req){chunks.push(chunk);if(chunks.reduce((n,b)=>n+b.length,0)>65536)throw Error('QA request too large');}const body=Buffer.concat(chunks);
      if(req.url==='/__qa/control'){
        if(req.headers['x-qa-key']!==controlKey){res.writeHead(403);res.end();return;}
        const command=body.length?JSON.parse(body):{};
        if(command.action==='arm'){if(!['pass','dropBefore','dropAfter','holdAfter','duplicate'].includes(command.mode))throw Error('Unknown fault');stats.mode=command.mode;}
        if(command.action==='expire'){
          sql('neora_qa_auth',`UPDATE account.users SET security_version=security_version+1 WHERE id='${fixture.user.id}'; UPDATE session.refresh_sessions SET expires_at=now()-interval '1 second' WHERE user_id='${fixture.user.id}';`);
        }
        if(command.action==='stop')res.once('finish',stop);
        const result=state();res.writeHead(200,{'content-type':'application/json'});res.end(JSON.stringify(result));return;
      }
      const isOrder=req.method==='POST'&&req.url==='/api/v1/orders';const mode=isOrder?stats.mode:'pass';
      if(isOrder){stats.posts++;stats.mode='pass';}
      if(mode==='dropBefore'){stats.droppedBefore++;req.socket.destroy();return;}
      const send=async()=>{if(isOrder)stats.forwarded++;const response=await fetch('http://127.0.0.1:18080'+req.url,{method:req.method,headers:Object.fromEntries(Object.entries(req.headers).filter(([name])=>!['host','connection','content-length'].includes(name))),body:body.length?body:undefined,signal:AbortSignal.timeout(30000)});return {status:response.status,headers:response.headers,body:Buffer.from(await response.arrayBuffer())};};
      let answer;if(mode==='duplicate'){const both=await Promise.all([send(),send()]);stats.duplicates.push(both.map(r=>({status:r.status,id:JSON.parse(r.body).id})));answer=both[0];}else answer=await send();
      if(mode==='dropAfter'&&answer.status<300){stats.droppedAfter++;req.socket.destroy();return;}
      if(mode==='holdAfter'&&answer.status<300){stats.heldAfter++;return;}
      res.writeHead(answer.status,Object.fromEntries([...answer.headers].filter(([name])=>!['connection','transfer-encoding','content-length','content-encoding'].includes(name))));res.end(answer.body);
    }catch{if(!res.headersSent)res.writeHead(502,{'content-type':'application/json'});res.end(JSON.stringify({message:'QA transport unavailable'}));}
  });
  await new Promise((resolve,reject)=>{server.once('error',reject);server.listen(18180,'127.0.0.1',resolve);});
  fs.writeFileSync(path.join(root,'stack-ready.json'),JSON.stringify({owner:owner.id,pid:process.pid,proxy:18180,gateway:18080,isolated:true}));
  console.log('QA STACK READY: independent PostgreSQL/Redis/Kafka, seven services and fault proxy.');
  process.stdin.on('data',data=>{if(data.toString().trim()==='quit')stop();});process.on('SIGINT',()=>stop());process.on('SIGTERM',()=>stop());
  await stopped;
}finally{
  if(server){server.closeAllConnections();await new Promise(resolve=>server.close(resolve));}
  for(const child of children.reverse()){if(child.exitCode===null){child.kill();await Promise.race([new Promise(resolve=>child.once('exit',resolve)),sleep(5000)]);}}
  for(const log of logs)fs.closeSync(log);
  for(const entry of [...resources.containers].reverse()){
    const details=JSON.parse(docker(['inspect',entry.id]))[0];
    if(details.Config.Labels['neora.checkout.qa']!==owner.id||details.Name!=='/'+entry.name)throw Error('Refusing foreign container cleanup');
    docker(['rm','-f','-v',entry.id]);
  }
  fs.writeFileSync(path.join(root,'stack-cleanup.json'),JSON.stringify({owner:owner.id,containersRemoved:true,childrenStopped:true}));
  console.log('QA stack children/containers removed by exact owner.');
}
