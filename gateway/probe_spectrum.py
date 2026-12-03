import asyncio, aiohttp, json
async def main():
  async with aiohttp.ClientSession() as s:
    async with s.ws_connect('ws://127.0.0.1:8075/ws/', heartbeat=20, max_msg_size=0) as ws:
      await ws.send_str('SERVER DE CLIENT client=arch-spectrum-probe type=receiver')
      end=asyncio.get_event_loop().time()+6
      counts={}
      while asyncio.get_event_loop().time()<end:
        try: msg=await asyncio.wait_for(ws.receive(),timeout=1)
        except asyncio.TimeoutError: continue
        if msg.type==aiohttp.WSMsgType.TEXT:
          try: o=json.loads(msg.data)
          except: continue
          if o.get('type')=='config':
            c=o.get('value',{})
            print('CONFIG', {k:c.get(k) for k in ['center_freq','samp_rate','fft_size','fft_compression','audio_compression','profile_id','sdr_id']})
          elif o.get('type') in ('profiles','modes','receiver_details'):
            print('TEXT',o.get('type'))
        elif msg.type==aiohttp.WSMsgType.BINARY:
          op=msg.data[0]; counts[op]=counts.get(op,0)+1
          if counts[op]<=3: print('BIN',op,'len',len(msg.data)-1,'first',msg.data[1:17].hex())
      print('COUNTS',counts)
asyncio.run(main())
