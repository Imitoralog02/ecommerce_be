import fs from 'node:fs';
import path from 'node:path';
import {ROOT,NAMES,readJson,ownedDirectory,initialState,atomicJson,parseEnv,fileHash,inside} from './dev-services/core.mjs';

// Prepare a NEW, stopped supervisor. Never rewrite an existing private snapshot.
const [directory,sourceDirectory,customerDirectory]=process.argv.slice(2);
if(!directory||!sourceDirectory||!customerDirectory)throw Error('Expected new manager, original manager and Customer config manager directories');
const original=path.resolve(ROOT,sourceDirectory),customerRoot=path.resolve(ROOT,customerDirectory);
for(const folder of [original,customerRoot])if(!inside(path.join(ROOT,'.local-runtime'),folder))throw Error('Private config must belong to this workspace');
const source=readJson(path.join(original,'state.json')),customerState=readJson(path.join(customerRoot,'state.json'));
const baseFile=path.join(original,'environment.private.json');
if(fileHash(baseFile)!==source.config.snapshotHash)throw Error('Original frozen base config changed');
const base=readJson(baseFile),environment={...base};
const overlay=customerState.config.chatbotEnvironment;
if(!overlay)throw Error('Expected explicitly recorded Customer configuration');
const customerFile=path.resolve(customerRoot,overlay.file);
if(!inside(customerRoot,customerFile)||fileHash(customerFile)!==overlay.sha256)throw Error('Customer private override hash mismatch');
const customer=readJson(customerFile);
for(const [key,value] of Object.entries(customer)){
  if(value!==base[key]&&!/^(?:NEORA_CHATBOT_|GEMINI_)/.test(key))throw Error('Customer override changes a protected shared setting: '+key);
}
// Do not consume unfinished SEPAY_* edits from .env. COD remains available.
Object.assign(environment,{INVENTORY_URL:'http://localhost:8087',PAYMENT_URL:'http://localhost:8088',
  INVENTORY_DB_URL:'jdbc:postgresql://127.0.0.1:5433/ecommerce_inventory',PAYMENT_DB_URL:'jdbc:postgresql://127.0.0.1:5433/ecommerce_payment',
  PAYMENT_REMOTE_ENABLED:'true',PAYMENT_TOPIC:'payment.lifecycle.v1',SEPAY_SANDBOX_ENABLED:'false',
  SEPAY_MERCHANT_ID:'',SEPAY_SECRET_KEY:'',SEPAY_IPN_SECRET:'',SEPAY_PUBLIC_BASE_URL:''});
parseEnv(Object.entries(environment).map(([key,value])=>`${key}=${value}`).join('\n'));
const {dir,owner}=ownedDirectory(directory,8080);
if(fs.existsSync(path.join(dir,'state.json'))||fs.existsSync(path.join(dir,'environment.private.json')))throw Error('Destination must be a new unused manager');
const state=initialState(owner),baseTarget=path.join(dir,'environment.private.json');
atomicJson(baseTarget,environment);
const customerTarget=path.join(dir,'environments/customer.private.json');
const customerEnvironment={...environment};
for(const [key,value] of Object.entries(customer))if(/^(?:NEORA_CHATBOT_|GEMINI_)/.test(key))customerEnvironment[key]=value;
atomicJson(customerTarget,customerEnvironment);
state.config={...source.config,snapshotHash:fileHash(baseTarget),serviceEnvironments:{customer:{file:'environments/customer.private.json',sha256:fileHash(customerTarget)}},
  preparedFrom:{base:fileHash(baseFile),customer:fileHash(customerFile)}};
atomicJson(path.join(dir,'state.json'),state);
console.log(JSON.stringify({prepared:true,directory:dir,services:NAMES.length,sandboxEnabled:false,protectedBasePreserved:true,customerOverridePreserved:true}));
