import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { execFileSync, spawn } from 'node:child_process';
import { ROOT, NAMES, windows, readJson, sameProcess, sleep, fileHash } from './core.mjs';

test('all registered isolated JVMs cover lifecycle, recovery, versions and identity safety', { timeout: 600000 }, async t => {
  assert.equal(process.platform,'win32','Windows fixture required; do not silently skip lifecycle tests');
  const base=Number(process.env.NEORA_DEV_TEST_PORT_BASE||8380);
  assert.ok(base>=1024 && base<=64990);
  const run=path.join(ROOT,'.local-runtime/dev-manager-tests',crypto.randomUUID());
  fs.mkdirSync(run,{recursive:true});
  const state=path.join(run,'state with spaces'),classes=path.join(run,'classes'),source=path.join(run,'src');
  const envFile=path.join(run,'fixture.env');fs.writeFileSync(envFile,'SPRING_PROFILES_ACTIVE=dev\nJWT_SECRET=fixture-only-not-a-real-service-secret\nFIXTURE_LITERAL=2026-12-26T20:00:00.0000000Z\n');
  const originalEnvHash=fs.existsSync(path.join(ROOT,'.env'))?fileHash(path.join(ROOT,'.env')):null;
  const javaBin=path.join(process.env.JAVA_HOME,'bin');
  const cli=path.join(ROOT,'scripts/dev-services/manager.mjs');
  const initial=windows('inventory',{pids:[],ports:NAMES.map((_,i)=>base+i)});
  assert.ok(Object.values(initial.ports).every(list=>!list.length),'Fixture ports must be free');
  fs.mkdirSync(source,{recursive:true});fs.mkdirSync(classes);
  const javaFiles=[path.join(ROOT,'scripts/dev-services/test-fixture/Fixture.java')];
  for(const name of NAMES){
    const main=name[0].toUpperCase()+name.slice(1)+'Application';
    const file=path.join(source,main+'.java');
    fs.writeFileSync(file,`package com.neora.${name}; public class ${main}{public static void main(String[] args)throws Exception{com.neora.devfixture.Fixture.start("${name}",args);}}`);
    javaFiles.push(file);
  }
  execFileSync(path.join(javaBin,'javac.exe'),['--release','21','-d',classes,...javaFiles],{windowsHide:true});
  const migrationDir=path.join(classes,'db/migration');fs.mkdirSync(migrationDir,{recursive:true});
  const sources={};
  for(const version of ['v1','v2','bad','schema-change']){
    const folder=path.join(run,version);fs.mkdirSync(folder);sources[version]=folder;
    fs.writeFileSync(path.join(classes,'fixture-version.txt'),version);
    fs.writeFileSync(path.join(migrationDir,'V1__fixture.sql'),version==='schema-change'?'SELECT 2;':'SELECT 1;');
    for(const name of NAMES){
      const main=name[0].toUpperCase()+name.slice(1)+'Application';
      execFileSync(path.join(javaBin,'jar.exe'),['--create','--file',path.join(folder,name+'-service.jar'),'--main-class',`com.neora.${name}.${main}`,'-C',classes,'.'],{windowsHide:true});
    }
  }
  function command(action,service='all',extra=[],success=true){
    let output;
    try { output=execFileSync(process.execPath,[cli,action,'--service',service,'--state',state,'--port-base',String(base),'--env-file',envFile,'--json',...extra],{cwd:ROOT,encoding:'utf8',windowsHide:true,timeout:180000,maxBuffer:2*1024*1024}); }
    catch(error){if(success)throw Error('Fixture command failed: '+action+' '+service+': '+String(error.stderr||error.message));return String(error.stderr);}
    if(!success)throw Error('Expected fixture command to be rejected');
    return JSON.parse(output);
  }
  const status=()=>command('status');
  const raw=()=>readJson(path.join(state,'state.json'));
  async function until(condition,label,seconds=60){const end=Date.now()+seconds*1000;while(Date.now()<end){if(await condition())return;await sleep(700);}throw Error('Timed out: '+label);}
  async function version(name){const response=await fetch(`http://127.0.0.1:${base+NAMES.indexOf(name)}/version`,{signal:AbortSignal.timeout(3000)});return response.text();}
  let foreign;
  async function step(name,body){
    let failure;
    await t.test(name,async()=>{try{await body();}catch(error){failure=error;throw error;}});
    if(failure)throw failure;
  }
  try{
    let v1,v2;
    await step('snapshot v1 and start all registered services',()=>{
      v1=command('release','all',['--release-directory',sources.v1]).release;
      command('start');assert.equal(status().services.filter(s=>s.health==='UP').length,NAMES.length);
      const wrapper=JSON.parse(execFileSync('pwsh',['-NoProfile','-File',path.join(ROOT,'scripts/dev-services.ps1'),'status','-StateDirectory',state,'-PortBase',String(base),'-Json'],{cwd:ROOT,encoding:'utf8',windowsHide:true}));
      assert.equal(wrapper.services.filter(s=>s.health==='UP').length,NAMES.length);
    });
    await step('start is idempotent and manual stop is not auto-restarted',async()=>{
      const before=status().services.map(s=>s.pid);command('start');assert.deepEqual(status().services.map(s=>s.pid),before);
      command('stop','cart');await sleep(11000);const stopped=status().services.find(s=>s.name==='cart');assert.equal(stopped.pid,null);assert.equal(stopped.desired,'stopped');
      command('start','cart');assert.equal(await version('cart'),'v1');
    });
    await step('unexpected JVM exit is recovered automatically',async()=>{
      const before=raw().services.cart.process;process.kill(before.pid,'SIGKILL');
      await until(()=>{const s=status().services.find(s=>s.name==='cart');return s.pid && s.pid!==before.pid && s.health==='UP' && s.restarts>=1;},'auto restart');
    });
    await step('HTTP503 dependency degradation does not cause restart storms',async()=>{
      const flag=path.join(state,'logs/auth/degraded.flag'),pid=raw().services.auth.process.pid;fs.writeFileSync(flag,'fixture');
      try{await until(()=>status().services.find(s=>s.name==='auth').health==='degraded','degraded health');await sleep(11000);assert.equal(raw().services.auth.process.pid,pid);}
      finally{fs.unlinkSync(flag);}
      await until(()=>status().services.find(s=>s.name==='auth').health==='UP','dependency recovery');
    });
    await step('successful release update and rollback select real different versions',async()=>{
      v2=command('release','all',['--release-directory',sources.v2]).release;
      command('restart','all',['--release-id',v2]);assert.equal(await version('auth'),'v2');
      command('rollback','auth');assert.equal(await version('auth'),'v1');assert.equal(raw().services.auth.previousRelease,v2);
      const pid=raw().services.cart.process.pid;command('restart','cart');assert.notEqual(raw().services.cart.process.pid,pid);
    });
    await step('bad startup restores the previously healthy version',async()=>{
      const bad=command('release','all',['--release-directory',sources.bad]).release;
      assert.match(command('restart','auth',['--release-id',bad],false),/recovery attempted/);
      assert.equal(await version('auth'),'v1');assert.equal(raw().services.auth.currentRelease,v1);
    });
    await step('migration changes and tampered artifacts are rejected before stopping healthy JVM',()=>{
      const changed=command('release','all',['--release-directory',sources['schema-change']]).release;
      const before=raw().services.auth.process.pid;
      assert.match(command('restart','auth',['--release-id',changed],false),/migration signature/);assert.equal(raw().services.auth.process.pid,before);
      const jar=path.join(state,'releases',changed,'auth-service.jar');fs.appendFileSync(jar,'tamper');
      assert.match(command('restart','auth',['--release-id',changed],false),/modified/);assert.equal(raw().services.auth.process.pid,before);
    });
    await step('foreign port and mismatched process identity are never terminated',async()=>{
      command('stop','customer');
      foreign=spawn(process.execPath,['-e',`require('http').createServer((q,s)=>s.end('foreign')).listen(${base+6},'127.0.0.1')`],{windowsHide:true,stdio:'ignore'});
      await until(async()=>{try{return await version('customer')==='foreign';}catch{return false;}},'foreign fixture listener');
      assert.match(command('start','customer',[],false),/unowned process/);
      const meta=windows('inventory',{pids:[foreign.pid],ports:[]}).processes[0];
      assert.throws(()=>windows('stop',{process:{...meta,commandHash:'0'.repeat(64)}}),/Windows helper stop failed/);
      assert.equal(await version('customer'),'foreign');foreign.kill();foreign=null;await sleep(300);
      command('start','customer');
    });
    await step('native stderr rotation retains append target and log command reads app log',async()=>{
      const file=path.join(state,'logs/cart/stderr.log');fs.appendFileSync(file,'x'.repeat(5*1024*1024+1));
      const pid=raw().services.cart.process.pid;await until(()=>fs.existsSync(file+'.1'),'log rotation');assert.equal(raw().services.cart.process.pid,pid);
      await fetch(`http://127.0.0.1:${base+3}/stderr`);
      await until(()=>fs.readFileSync(file,'utf8').includes('fixture-after-rotation'),'JVM appends after rotation');
      assert.ok(fs.statSync(file).size<1024,'No sparse hole after truncating inherited log handle');
      const output=execFileSync(process.execPath,[cli,'logs','--state',state,'--service','auth','--tail','10'],{encoding:'utf8',windowsHide:true});assert.match(output,/started auth/);
    });
    await step('supervisor restart reattaches surviving JVMs without replacing them',async()=>{
      const before=status().services.map(s=>s.pid),manager=raw().manager;
      windows('stop',{process:manager});await sleep(500);assert.equal(status().supervisor,'stopped');
      command('start');assert.deepEqual(status().services.map(s=>s.pid),before);
    });
    await step('repeated startup crashes open circuit and manual start recovers',async()=>{
      const file=path.join(state,'logs/cart/crash-loop.flag');fs.writeFileSync(file,'fixture');
      process.kill(raw().services.cart.process.pid,'SIGKILL');
      await until(()=>status().services.find(s=>s.name==='cart').status==='failed','bounded restart circuit',100);
      fs.unlinkSync(file);command('start','cart');assert.equal(status().services.find(s=>s.name==='cart').health,'UP');
    });
    await step('stop all and shutdown leave no owned process; original dev env unchanged',()=>{
      command('stop');assert.equal(status().services.filter(s=>s.pid).length,0);command('shutdown');assert.equal(fs.existsSync(path.join(ROOT,'.env'))?fileHash(path.join(ROOT,'.env')):null,originalEnvHash);
    });
  }finally{
    if(foreign)foreign.kill();
    try{if(readJson(path.join(state,'manager.lock'))){command('stop');command('shutdown');}}catch{
      const snapshot=raw();
      for(const item of Object.values(snapshot?.services||{}))if(item.process?.jar?.startsWith(run)){
        const actual=windows('inventory',{pids:[item.process.pid],ports:[]}).processes[0];if(sameProcess(item.process,actual))windows('stop',{process:item.process});
      }
      if(snapshot?.manager){const actual=windows('inventory',{pids:[snapshot.manager.pid],ports:[]}).processes[0];if(sameProcess(snapshot.manager,actual))windows('stop',{process:snapshot.manager});}
    }
  }
  console.log('Fixture evidence: '+run+'; no real DB/Redis/Kafka/app operations.');
});
