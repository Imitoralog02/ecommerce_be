import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import {spawn,spawnSync} from 'node:child_process';
import {ROOT,OUTPUT,ciEnvironment,requireOwnedContainer,loopbackPort,validateReports} from './core.mjs';

const manifestFile=path.join(OUTPUT,'containers.json');
const lockFile=path.join(OUTPUT,'runner.lock');
const sleep=ms=>new Promise(resolve=>setTimeout(resolve,ms));
function docker(args,input){
  const result=spawnSync('docker',args,{cwd:ROOT,input,encoding:'utf8',windowsHide:true,maxBuffer:4*1024*1024,timeout:120000});
  if(result.error||result.status!==0)throw Error('CI Docker command failed: '+args[0]+' (check Docker/images, no dev credentials are used)');
  return result.stdout.trim();
}
function inspect(id){return JSON.parse(docker(['inspect',id]))[0];}
function save(value){fs.writeFileSync(manifestFile,JSON.stringify(value,null,2));}
function cleanup(manifest){
  const errors=[];
  for(const item of [...manifest.containers].reverse()){
    try{
      const found=docker(['ps','-a','--no-trunc','--filter','id='+item.id,'--format','{{.ID}}']);
      if(!found)continue;
      requireOwnedContainer(inspect(item.id),item,manifest.run);
      docker(['rm','-f','-v',item.id]);
    }catch(error){errors.push(error.message);}
  }
  if(errors.length)throw Error(errors.join('; '));
  if(fs.existsSync(manifestFile))fs.unlinkSync(manifestFile);
}
function create(manifest,name,image,args,env={}){
  const result=spawnSync('docker',['create','--name',name,'--label','neora.ci.run='+manifest.run,'--label','neora.ci.repository='+ROOT,...args,image],
    {cwd:ROOT,env:{...process.env,...env},encoding:'utf8',windowsHide:true,timeout:120000});
  if(result.error||result.status!==0||!/^[a-f0-9]{64}$/.test(result.stdout.trim()))throw Error('Cannot create owned CI container: '+name);
  const item={id:result.stdout.trim(),name};manifest.containers.push(item);save(manifest);
  docker(['start',item.id]);return item;
}
async function ready(check,label){
  for(let attempt=0;attempt<60;attempt++){try{if(check())return;}catch{/* Initialization is still in progress. */}await sleep(500);}
  throw Error('CI service not ready: '+label);
}
async function gradle(env){
  const args=['-Pci=true','--no-daemon','--no-parallel','--max-workers=2','--project-cache-dir','.ci-build/gradle-cache','clean','check','bootJar','--continue','--console=plain','--warning-mode=fail'];
  const executable=process.platform==='win32'?'cmd.exe':'bash';
  const arguments_=process.platform==='win32'?['/d','/s','/c','""'+path.join(ROOT,'gradlew.bat')+'" '+args.join(' ')+'"']:['./gradlew',...args];
  await new Promise((resolve,reject)=>{
    const child=spawn(executable,arguments_,{cwd:ROOT,env,stdio:'inherit',windowsHide:true,windowsVerbatimArguments:process.platform==='win32'});
    child.once('error',reject);child.once('exit',code=>code===0?resolve():reject(Error('CI Gradle lint/test/build failed')));
  });
}
async function main(){
  if(process.argv[2]==='cleanup'){
    if(fs.existsSync(lockFile)){
      const owner=JSON.parse(fs.readFileSync(lockFile,'utf8'));
      let alive=true;try{process.kill(owner.pid,0);}catch(error){alive=error.code!=='ESRCH';}
      if(owner.repository!==ROOT||alive)throw Error('CI runner/unknown lock is still active; cleanup refused');
    }
    if(fs.existsSync(manifestFile)){const manifest=JSON.parse(fs.readFileSync(manifestFile,'utf8'));if(manifest.repository!==ROOT||!/^[a-f0-9]{32}$/.test(manifest.run))throw Error('Foreign CI manifest');cleanup(manifest);}
    if(fs.existsSync(lockFile))fs.unlinkSync(lockFile);
    return;
  }
  fs.mkdirSync(OUTPUT,{recursive:true});
  let lock;
  try{lock=fs.openSync(lockFile,'wx');fs.writeFileSync(lock,JSON.stringify({pid:process.pid,repository:ROOT}));}
  catch{throw Error('CI run/lock already exists. Inspect .ci-build before starting another local run');}
  const manifest={repository:ROOT,run:crypto.randomUUID().replaceAll('-',''),containers:[]};
  try{
    if(fs.existsSync(manifestFile))throw Error('Unfinished CI resources; run node scripts/ci/backend.mjs cleanup first');
    docker(['version','--format','{{.Server.Version}}']);
    for(const image of ['postgres:17','redis:7.4-alpine']){
      try{docker(['image','inspect',image]);}catch{console.log('Fetching CI image: '+image);docker(['pull',image]);}
    }
    const password=crypto.randomBytes(24).toString('hex');
    const pg=create(manifest,'neora-ci-pg-'+manifest.run,'postgres:17',
      ['--tmpfs','/var/lib/postgresql/data:rw,size=512m','-p','127.0.0.1::5432','-e','POSTGRES_USER=neora_ci_admin','-e','POSTGRES_DB=postgres','-e','POSTGRES_PASSWORD'],{POSTGRES_PASSWORD:password});
    // Append the server command via Docker's config, not a shell command.
    // redis defaults persist; explicitly disable both persistence mechanisms.
    const redisName='neora-ci-redis-'+manifest.run;
    const redisId=docker(['create','--name',redisName,'--label','neora.ci.run='+manifest.run,'--label','neora.ci.repository='+ROOT,
      '--tmpfs','/data:rw,size=64m','-p','127.0.0.1::6379','redis:7.4-alpine','redis-server','--appendonly','no','--save','']);
    if(!/^[a-f0-9]{64}$/.test(redisId))throw Error('Invalid CI Redis identity');
    const redis={id:redisId,name:redisName};manifest.containers.push(redis);save(manifest);docker(['start',redis.id]);
    await ready(()=>docker(['exec',pg.id,'pg_isready','-h','127.0.0.1','-U','neora_ci_admin','-d','postgres']).includes('accepting connections'),'PostgreSQL');
    await ready(()=>docker(['exec',redis.id,'redis-cli','ping'])==='PONG','Redis');
    const sql=`CREATE ROLE neora_ci_test LOGIN PASSWORD '${password}' NOSUPERUSER CREATEDB;
CREATE DATABASE neora_ci_control OWNER neora_ci_test TEMPLATE template0;`;
    docker(['exec','-i',pg.id,'psql','-X','-q','-w','-v','ON_ERROR_STOP=1','-U','neora_ci_admin','-d','postgres'],sql);
    docker(['exec','-i',pg.id,'psql','-X','-q','-w','-v','ON_ERROR_STOP=1','-U','neora_ci_test','-d','neora_ci_control'],
      `CREATE TABLE public.neora_ci_owner(run_id text NOT NULL); INSERT INTO public.neora_ci_owner VALUES ('${manifest.run}');`);
    docker(['exec',redis.id,'redis-cli','SET','neora:ci:owner',manifest.run]);
    const pgPort=loopbackPort(docker(['port',pg.id,'5432/tcp'])),redisPort=loopbackPort(docker(['port',redis.id,'6379/tcp']));
    console.log('CI PostgreSQL/Redis created on disposable loopback ports; dev .env/services are not used.');
    await gradle(ciEnvironment(process.env,manifest.run,pgPort,redisPort,password));
    const summary=validateReports();
    const leaked=docker(['exec',pg.id,'psql','-X','-q','-w','-U','neora_ci_admin','-d','postgres','-At','-c',"SELECT count(*) FROM pg_database WHERE datname LIKE 'ecommerce_test_%'"]);
    if(leaked!=='0')throw Error('Test database cleanup incomplete inside CI container');
    const controlTables=docker(['exec',pg.id,'psql','-X','-q','-w','-U','neora_ci_test','-d','neora_ci_control','-At','-c',"SELECT count(*) FROM pg_tables WHERE schemaname<>'information_schema' AND schemaname !~ '^pg_'"]);
    if(controlTables!=='1')throw Error('A test bypassed its disposable database and modified CI control schema');
    fs.writeFileSync(path.join(OUTPUT,'summary.json'),JSON.stringify({...summary,isolated:true},null,2));
    console.log('PASS backend CI: '+JSON.stringify(summary));
  }finally{
    try{if(manifest.containers.length)cleanup(manifest);}
    finally{fs.closeSync(lock);fs.unlinkSync(lockFile);}
  }
}
main().catch(error=>{console.error(error.message);process.exitCode=1;});
