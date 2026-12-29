import test from 'node:test';
import assert from 'node:assert/strict';
import { SMTPServer } from 'smtp-server';
import { sendNotice, validateMail } from './smtp.mjs';

const notice={id:'a'.repeat(32),code:'OFFSITE_FAILED',owner:'b'.repeat(12),at:'2026-01-01T00:00:00Z'};
const config={host:'127.0.0.1',port:1025,secure:false,from:'backup@example.test',to:'operator@example.test'};
async function fixture(reject=false){
  const messages=[];
  const server=new SMTPServer({secure:false,authOptional:true,disabledCommands:['AUTH','STARTTLS'],logger:false,
    onRcptTo(address,session,callback){callback(reject?Object.assign(Error('private-smtp-password must not escape'),{responseCode:550}):undefined);},
    onData(stream,session,callback){let raw='';stream.on('data',chunk=>raw+=chunk);stream.on('end',()=>{messages.push(raw);callback();});},
  });
  await new Promise((resolve,reject)=>{server.once('error',reject);server.listen(0,'127.0.0.1',resolve);});
  return {server,messages,port:server.server.address().port,close:()=>new Promise(resolve=>server.close(resolve))};
}
test('real SMTP exchange accepts intended test recipient and fixed correlation ID',async()=>{
  const s=await fixture();try{
    const sent=await sendNotice({...config,port:s.port},notice,{testMode:true});
    assert.equal(sent.accepted,true);assert.equal(s.messages.length,1);
    assert.match(s.messages[0],/To: operator@example.test/);assert.match(s.messages[0],/OFFSITE_FAILED/);
    assert.match(s.messages[0],new RegExp(notice.id+'@neora-backup.local'));
    assert(!s.messages[0].includes('password='));assert(!s.messages[0].includes('accessToken'));
  }finally{await s.close();}
});
test('recipient rejection is failure and does not expose provider response',async()=>{
  const s=await fixture(true);try{
    await assert.rejects(sendNotice({...config,port:s.port},notice,{testMode:true}),error=>{
      assert.match(error.message,/^SMTP_/);assert(!error.message.includes('private-smtp-password'));return true;
    });assert.equal(s.messages.length,0);
  }finally{await s.close();}
});
test('unreachable SMTP reports failure instead of accepted mail',async()=>{
  const s=await fixture();const port=s.port;await s.close();
  await assert.rejects(sendNotice({...config,port},notice,{testMode:true}),/^Error: SMTP_/);
});
test('production refuses local Mailpit, placeholder recipients and missing authentication',()=>{
  assert.throws(()=>validateMail(config),/REAL_RECIPIENT/);
  assert.throws(()=>validateMail({...config,from:'backup@neora.vn',to:'ops@neora.vn',user:'u',password:'p'}),/HOST_SCOPE/);
  assert.throws(()=>validateMail({...config,host:'smtp.neora.vn',from:'backup@neora.vn',to:'ops@neora.vn'}),/AUTH/);
});
test('test-mode cannot redirect mail to an external SMTP server',()=>{
  assert.throws(()=>validateMail({...config,host:'smtp.example.com'},true),/HOST_SCOPE/);
});
test('IPv6 loopback follows the same test-only scope as IPv4 loopback',()=>{
  assert.equal(validateMail({...config,host:'::1'},true).host,'::1');
  assert.throws(()=>validateMail({...config,host:'::1',from:'backup@neora.vn',to:'ops@neora.vn',user:'u',password:'p'}),/HOST_SCOPE/);
});
test('addresses and event metadata cannot inject mail headers or attachment content',async()=>{
  assert.throws(()=>validateMail({...config,to:'operator@example.test\r\nBcc: victim@example.com'},true),/ADDRESS/);
  assert.throws(()=>validateMail({...config,from:'Operator <operator@example.test>'},true),/ADDRESS/);
  await assert.rejects(sendNotice(config,{...notice,code:'FAILED\r\nprivate'},{testMode:true}),/NOTICE/);
});
