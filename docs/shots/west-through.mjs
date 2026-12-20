// Both walls of the same through train. The route changes at Maibara.
const names = ['南彦根', '彦根', '米原', '醒ケ井', '近江長岡', '柏原', '関ケ原', '垂井', '大垣'];
const blue = '#0072bc', orange = '#f57224';
const shots = ['left', 'right'].map((travelSide, i) => {
  const docTrain = {
    status: 'moving', display: { travelSide }, carriage: { number: 5 },
    lastDeparture: { station: { name: names[0] } }, nextStation: { name: names[1], resolved: true },
    service: { name: '普通' }, destination: { name: '大垣' }, line: { color: blue },
    schedule: { present: true, state: 'in_transit', entryIndex: 1,
      stops: names.map((filter, entryIndex) => ({ filter, entryIndex, outgoingColor: entryIndex < 2 ? blue : orange })) },
  };
  const json = JSON.stringify({ stations: names.map(name => ({ name })), docTrain });
  const panel = `{Screen:"create_train_controlling_systems:west_vision",Data:'${json}',X:8f,Y:8f,Width:32f,Height:16f}`;
  const name = 'west-through-' + travelSide;
  return { name, output: 'docs/images/' + name + '.png', camera: [0.5,-58.12,2.61,0,0], wait: i ? 50 : 115,
    commands: ['setblock 0 -57 3 air', `setblock 0 -57 3 create_train_controlling_systems:train_lcd_base[facing=north]{Panels:[${panel}]}`] };
});
console.log(JSON.stringify({ setup: ['fill -5 -60 4 5 -52 4 minecraft:smooth_stone', 'clear @p'], shots }, null, 2));
