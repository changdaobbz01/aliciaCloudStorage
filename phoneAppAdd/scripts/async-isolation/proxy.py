import os
import http.client
import http.server
import json
from pathlib import Path
import threading
import urllib.parse

LAB=Path(os.environ['ALICIA_ASYNC_LAB']).resolve()
LOCK=threading.RLock()
ACTORS={'isolated-owner':87,'isolated-receiver':88,'isolated-other':89,'isolated-empty':90}
GATES={}
RECORDS=[]


def public_gate(gate):
    return {key:value for key,value in gate.items() if key!='event'}


class Handler(http.server.BaseHTTPRequestHandler):
    def log_message(self,*args):pass

    def answer(self,code,body,headers=()):
        if not isinstance(body,bytes):body=json.dumps(body).encode()
        self.send_response(code)
        for key,value in headers:
            if key.lower() in ['content-type','content-disposition','accept-ranges']:self.send_header(key,value)
        self.send_header('Content-Length',str(len(body)));self.end_headers()
        self.wfile.write(body)

    def run(self):
        parsed=urllib.parse.urlsplit(self.path)
        path=parsed.path
        query={k:v[-1] for k,v in urllib.parse.parse_qs(parsed.query).items()}
        data=self.rfile.read(int(self.headers.get('Content-Length',0)))
        actor=ACTORS.get(self.headers.get('Authorization','').removeprefix('Bearer '))
        if path.startswith('/lab/'):
            action=path.rsplit('/',1)[-1]
            with LOCK:
                if action=='arm':
                    name=query['name']
                    assert name not in GATES
                    GATES[name]=dict(name=name,path=query['path'],method=query.get('method','GET'),actor=int(query.get('actor','88')),
                        port=int(query.get('port','18765')),status=int(query.get('status','200')),claimed=False,seen=False,done=False,
                        event=threading.Event(),resultIds=[],writes=0)
                elif action=='release':GATES[query['name']]['event'].set()
                elif action in ['reset','normal']:
                    for gate in GATES.values():
                        gate['claimed']=True;gate['event'].set()
                if query.get('name') in GATES:self.answer(200,public_gate(GATES[query['name']]))
                else:self.answer(200,dict(gates={k:public_gate(v) for k,v in GATES.items()},records=RECORDS))
            return
        gate=None
        with LOCK:
            for candidate in GATES.values():
                if not candidate['claimed'] and candidate['path']==path and candidate['actor']==actor and candidate['method']==self.command and candidate['port']==self.server.server_address[1]:
                    candidate['claimed']=True;gate=candidate;break
                # Signed object requests have no bearer header; match the unique fixture object path.
                if not candidate['claimed'] and path.startswith('/object/') and candidate['path']==path and candidate['method']==self.command and candidate['port']==self.server.server_address[1]:
                    candidate['claimed']=True;gate=candidate;break
        if gate is not None and gate['status']!=200:
            code,body,headers=gate['status'],json.dumps(dict(error='delayed-'+gate['name'])).encode(),[]
        elif path.startswith('/api/identity/auth/'):
            payload=json.loads(data or b'{}')
            if path.endswith('/logout'):code,body,headers=200,b'{"message":"logged out"}',[]
            else:
                name=(payload.get('identifier') or payload.get('refreshToken','').removeprefix('refresh-') or 'receiver').split('@',1)[0]
                if name not in ['owner','receiver','other','empty']:name='receiver'
                token='isolated-'+name
                user=dict(id=ACTORS[token],phoneNumber=name,email=name+'@example.test',nickname=name,role='USER',status='ACTIVE',createdAt='2026-12-13T10:00:00',tokenVersion=0,appRoles={})
                code,body,headers=200,json.dumps(dict(token=token,refreshToken='refresh-'+name,user=user)).encode(),[]
        elif path=='/api/cloud-profile/me':
            uid=actor or 88
            code,body,headers=200,json.dumps(dict(id=uid,phoneNumber=str(uid),nickname='receiver' if uid==88 else 'other',role='USER',status='ACTIVE',createdAt='2026-12-13T10:00:00',storageQuotaBytes=1000000000,usedBytes=0,remainingBytes=1000000000,appRoles={})).encode(),[]
        elif path=='/api/app-package/version':
            code,body,headers=200,b'{"available":false,"versionName":"0.1.15","releaseNotes":"","downloadUrl":""}',[]
        elif path.startswith('/rag'):
            code,body,headers=404,b'{"error":"isolated rag disabled"}',[]
        elif path.startswith('/object/'):
            files=list(LAB.glob('objects-*/'+path.rsplit('/',1)[-1]+'/final'))
            code,body,headers=(200,files[0].read_bytes(),[('content-type','application/octet-stream')]) if len(files)==1 else (404,b'{}',[])
        elif path.startswith(('/api/storage/','/api/share-links','/api/public/share-links/')):
            conn=http.client.HTTPConnection('127.0.0.1',18764,timeout=30)
            try:
                h={k:v for k,v in self.headers.items() if k.lower() not in ['host','connection','accept-encoding']}
                conn.request(self.command,self.path,data or None,h)
                response=conn.getresponse();code,body,headers=response.status,response.read(),response.getheaders()
            finally:conn.close()
        else:code,body,headers=404,b'{}',[]
        record=dict(port=self.server.server_address[1],method=self.command,path=self.path,actor=actor,status=code,gate=gate['name'] if gate else None)
        if self.command=='POST' and path.endswith('/save'):
            record['request']=json.loads(data)
            if code==200:record['result']=json.loads(body)
        with LOCK:
            RECORDS.append(record)
            with (LAB/'requests.jsonl').open('a',encoding='utf-8') as out:out.write(json.dumps(record,ensure_ascii=False)+'\n')
            if gate:
                gate['seen']=True
                if code==200 and self.command=='POST' and path.endswith('/save'):gate['resultIds']=[node['id'] for node in json.loads(body)]
        if gate:gate['event'].wait(25)
        try:self.answer(code,body,headers)
        except (BrokenPipeError,ConnectionResetError):pass
        finally:
            if gate:
                with LOCK:gate['done']=True;gate['writes']+=1
    do_GET=do_POST=do_DELETE=do_PUT=run


secondary=http.server.ThreadingHTTPServer(('127.0.0.1',18766),Handler)
threading.Thread(target=secondary.serve_forever,daemon=True).start()
http.server.ThreadingHTTPServer(('127.0.0.1',18765),Handler).serve_forever()
