// Disposable loopback fixture for test-backup-delivery.ps1, never a mail relay.
import fs from 'node:fs';
import path from 'node:path';
import { SMTPServer } from 'smtp-server';
const root=process.argv[2];
const owner=JSON.parse(fs.readFileSync(path.join(root,'test-owner.json'),'utf8'));
if(!/^[a-f0-9]{32}$/.test(owner.token)||path.basename(root)!==owner.token)throw Error('Fixture ownership mismatch');
const messages=[];
const write=()=>fs.writeFileSync(path.join(root,'smtp-state.json'),JSON.stringify({pid:process.pid,port:server.server.address().port,messages}));
const server=new SMTPServer({secure:false,authOptional:true,disabledCommands:['AUTH','STARTTLS'],logger:false,
  onRcptTo(address,session,callback){
    const control=path.join(root,'smtp-control.json');
    const rejected=fs.existsSync(control)&&JSON.parse(fs.readFileSync(control,'utf8')).reject===true;
    callback(rejected?Object.assign(Error('Fixture recipient refused'),{responseCode:550}):undefined);
  },
  onData(stream,session,callback){let raw='';stream.on('data',chunk=>raw+=chunk);stream.on('end',()=>{messages.push(raw);write();callback();});},
});
server.listen(0,'127.0.0.1',write);
process.stdin.on('data',()=>server.close(()=>process.exit(0)));
