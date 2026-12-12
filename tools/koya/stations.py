"""Station table of the Koya line (Sakaihigashi - Kawachinagano) and the Semboku line (Nakamozu - Izumichuo).

Track numbers follow the real track numbers. kind: 'island4' (two islands, tracks 1 | A | 2 3 | B | 4), 'side2' (opposed
side platforms, 1 = down, 2 = up), 'island2' (one island between 1 = down and 2 = up).
Sources: ja.wikipedia station articles (structure, track numbers, facilities), N02 2023 for positions.
"""

KOYA = [
    dict(id='NK56', name='堺東', kana='さかいひがし', en='Sakaihigashi', kind='island4', km=0.0),
    dict(id='NK57', name='三国ヶ丘', kana='みくにがおか', en='Mikunigaoka', kind='side2', km=1.5),
    dict(id='NK58', name='百舌鳥八幡', kana='もずはちまん', en='Mozuhachiman', kind='side2', km=2.4),
    dict(id='NK59', name='中百舌鳥', kana='なかもず', en='Nakamozu', kind='island4', km=3.1),
    dict(id='NK60', name='白鷺', kana='しらさぎ', en='Shirasagi', kind='island4', km=4.1),
    dict(id='NK61', name='初芝', kana='はつしば', en='Hatsushiba', kind='side2', km=5.6),
    dict(id='NK62', name='萩原天神', kana='はぎはらてんじん', en='Hagiharatenjin', kind='side2', km=6.5),
    dict(id='NK63', name='北野田', kana='きたのだ', en='Kitanoda', kind='island4', km=8.3),
    dict(id='NK64', name='狭山', kana='さやま', en='Sayama', kind='side2', km=9.2),
    dict(id='NK65', name='大阪狭山市', kana='おおさかさやまし', en='Osakasayamashi', kind='side2', km=10.8),
    dict(id='NK66', name='金剛', kana='こんごう', en='Kongo', kind='island4', km=11.9),
    dict(id='NK67', name='滝谷', kana='たきだに', en='Takidani', kind='side2', km=13.6),
    dict(id='NK68', name='千代田', kana='ちよだ', en='Chiyoda', kind='side2', km=14.9),
    dict(id='NK69', name='河内長野', kana='かわちながの', en='Kawachinagano', kind='island4', km=17.0),
]

SEMBOKU = [
    dict(id='NK59', name='中百舌鳥', kana='なかもず', en='Nakamozu', kind='island4', km=0.0),
    dict(id='NK88', name='深井', kana='ふかい', en='Fukai', kind='island2', km=3.7),
    dict(id='NK89', name='泉ケ丘', kana='いずみがおか', en='Izumigaoka', kind='island2', km=7.8),
    dict(id='NK90', name='栂・美木多', kana='とが・みきた', en='Toga-Mikita', kind='island2', km=10.2),
    dict(id='NK91', name='光明池', kana='こうみょういけ', en='Komyoike', kind='island2', km=12.1),
    dict(id='NK92', name='和泉中央', kana='いずみちゅうおう', en='Izumichuo', kind='island2', km=14.3),
]

# N02 station feature names (as in the geojson) for locating each station on the OSM centreline.
N02_NAME = {'栂・美木多': '栂・美木多', '泉ケ丘': '泉ケ丘'}
