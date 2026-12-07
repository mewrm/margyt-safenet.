package cat.mewrm.creatorkit;

/** Built-in hashtag groups. A group is {name, tags separated by spaces}. */
final class Tags {
    private Tags() {}

    static final String[][] GROUPS = {
        {"🔥 Популярное (FYP)", "#fyp #foryou #foryoupage #fypシ #fypage #viral #viralvideo #trending #trend #tiktok #tiktokviral #explore #explorepage #рекомендации #врек #топ #вирусное #хочуврек #тренды #хит #popular"},
        {"🚀 Вирусное и тренды", "#viral #viralvideo #viraltiktok #trend #trending #trendingnow #tiktoktrend #newtrend #challenge #challenges #тренд #тренды #челлендж #вирусное #вирусноевидео #хит #трендытикток #новыйтренд #хайп #hype #goviral #blowup #тренд2026"},
        {"🇷🇺 В рекомендации (RU)", "#рекомендации #врекомендации #хочуврек #хочувреки #вреки #реки #рек #врекомендации2026 #хочувтоп #топ #тикток #россия #русскийтикток #ру #снг #тиктокроссия #рекомендации2026 #хочуврекомендации #попасть_в_реки #врекиплиз #нарекомендации"},
        {"😂 Юмор", "#юмор #приколы #смешноевидео #смешно #мемы #мем #угар #ржака #комедия #шутки #стендап #funny #memes #meme #lol #comedy #humor #relatable #jokes #funnyvideo #fail #фейл #рофл #прикол"},
        {"🎭 Скетчи и актёрство", "#скетч #скетчи #сценка #актёр #актриса #пародия #озвучка #дубляж #актёрскаяигра #рольплей #acting #skit #skits #parody #roleplay #sketchcomedy #storytime #сториз #история #персонаж #образы"},
        {"🎵 Музыка и танцы", "#музыка #танцы #танец #трек #хит #новинкамузыки #песня #кавер #music #dance #dancechallenge #dancer #cover #lipsync #song #newmusic #singer #вокал #гитара #пианино #рэп #хипхоп #песнятикток #звук #sound"},
        {"💄 Красота и стиль", "#красота #макияж #стиль #мода #образ #маникюр #причёска #уход #косметика #beauty #makeup #makeuptutorial #outfit #ootd #grwm #skincare #hair #nails #style #fashion #lookoftheday #тренды_моды #луки #гардероб"},
        {"🍳 Еда и рецепты", "#еда #рецепты #рецепт #вкусно #готовим #кухня #быстрыерецепты #завтрак #ужин #десерт #выпечка #foodtok #food #recipe #recipes #cooking #baking #yummy #easyrecipe #asmrfood #кофе #пп #мукбанг #обзорнаеду"},
        {"🎮 Игры", "#игры #гейминг #геймер #стрим #прохождение #майнкрафт #роблокс #танки #игровоевидео #gaming #gamer #games #minecraft #roblox #gamingtiktok #streamer #fortnite #cs2 #valorant #genshin #gta #mobilegames #pubg #brawlstars"},
        {"📚 Знания и лайфхаки", "#лайфхак #лайфхаки #полезно #факты #интересно #знания #совет #советы #обучение #образование #учёба #lifehack #lifehacks #learnontiktok #didyouknow #facts #tips #education #howto #фактыдня #интересныефакты #наука #история #школа"},
        {"✈️ Путешествия", "#путешествия #путешествие #travel #природа #туризм #отпуск #поездка #отдых #море #горы #города #vacation #traveltiktok #wanderlust #nature #beach #adventure #hiking #roadtrip #europe #туристы #куда_поехать #открытие"},
        {"💪 Спорт и фитнес", "#спорт #фитнес #тренировка #тренировки #зож #мотивация #похудение #здоровье #бег #йога #gym #fitness #workout #sport #gymtok #fitnessmotivation #health #running #bodybuilding #футбол #баскетбол #воркаут #растяжка"},
        {"🐱 Животные", "#коты #кот #собаки #собака #животные #котики #милота #питомцы #щенок #котёнок #cat #cats #dog #dogs #pets #cute #puppy #kitten #animals #petsoftiktok #cattok #dogtok #милыеживотные #попугай #хомяк"},
        {"🚗 Авто и техника", "#авто #машины #машина #техника #гаджеты #обзор #тюнинг #дрифт #мото #мотоцикл #car #cars #cartok #tech #gadgets #review #drift #tuning #automotive #bmw #ремонт #телефон #iphone #android"},
        {"🎨 Творчество и арт", "#арт #рисунок #рисую #творчество #поделки #своимируками #скетчбук #иллюстрация #diy #art #drawing #artist #handmade #sketch #painting #illustration #digitalart #procreate #craft #дизайн #design #лепка #каллиграфия"},
        {"✨ Эстетика и настроение", "#эстетика #настроение #атмосфера #вайб #уют #мечты #цитаты #одиночество #aesthetic #vibes #mood #cozy #dreamy #pinterest #quotes #sad #deepthoughts #nightvibes #soft #эстетичное #душевное #закат #дождь"},
        {"🎬 Эдиты и монтаж", "#edit #эдит #эдиты #capcut #капкут #монтаж #переход #переходы #эффекты #videoedit #videoediting #transition #transitions #editing #aftereffects #velocity #slowmo #cinematic #презет #шаблон #templatecapcut #визуал"},
        {"🤖 ИИ и технологии", "#ии #нейросеть #нейросети #искусственныйинтеллект #технологии #программирование #код #вайбкодинг #ai #chatgpt #claude #aitools #technology #coding #programming #vibecoding #developer #python #android #app #startup #автоматизация"},
        {"🧩 Моды и плагины", "#margyt #margy #tiktokmod #tiktokmods #плагин #плагины #мод #моды #модтикток #модификация #plugin #plugins #tiktokplugin #modded #mewrm #creatorkit #apk #android"},
        {"♿ Доступность", "#доступность #доступнаясреда #инклюзия #инклюзивность #субтитры #титры #описаниевидео #жестовыйязык #сурдоперевод #accessibility #a11y #inclusion #inclusive #captions #closedcaptions #subtitles #audiodescription #signlanguage #deaftiktok #blindtiktok #disabilitytiktok #neurodiversity #доступно"},
        {"🌱 Новичкам", "#новичок #новичкитикток #первоевидео #начинающий #начинающийблогер #контент #творчество #растёмвместе #поддержка #взаимныеподписки #newcreator #newtiktoker #firstvideo #beginner #smallcreator #smallcreatorsupport #growwithme #поддержитеавтора"},
        {"📈 Рост и блогинг", "#блогер #блогинг #продвижение #раскрутка #контентмейкер #креатор #автор #идеидляконтента #контентплан #tiktokcreator #contentcreator #creator #growth #socialmedia #smm #creatortips #tiktokgrowth #algorithm #contentcreation #viraltips"},
        {"🏙️ Жизнь и влоги", "#лайфстайл #влог #влоги #деньизжизни #повседневность #жизнь #будни #утро #рутина #lifestyle #vlog #dayinmylife #life #routine #morningroutine #weekendvibes #minivlog #студент #работа #переезд #жизньблогера"},
        {"❤️ Отношения", "#любовь #отношения #пары #парочка #дружба #семья #свидание #сердце #love #relationship #couple #couplegoals #bestfriends #family #relationshipgoals #crush #romantic #мама #дети #подруги #друзья"},
        {"🎄 Новый год", "#новыйгод #новыйгод2027 #нг #нг2027 #зима #ёлка #праздник #подарки #снег #настроениеновыйгод #christmas #newyear #newyear2027 #winter #holiday #xmas #gift #santa #снегопад #каникулы #дедмороз"},
        {"🎓 Учёба и школа", "#учёба #школа #студент #универ #егэ #огэ #экзамены #домашка #лайфхакидляучёбы #репетитор #учитель #конспекты #study #studytok #studywithme #student #school #college #exam #homework #notes #productivity"},
        {"🧘 Мотивация и психология", "#мотивация #саморазвитие #психология #мысли #цитаты #успех #цели #привычки #продуктивность #спокойствие #осознанность #дисциплина #mindset #motivation #selfimprovement #psychology #selfcare #growth #discipline #habits #goals #inspiration"},
        {"🏡 Дом и интерьер", "#дом #интерьер #ремонт #уют #дизайнинтерьера #квартира #организация #уборка #идеидлядома #хранение #комната #мечтаквартира #homedecor #interior #interiordesign #cleaning #homeorganization #roomtour #apartment #diyhome #ikea"},
        {"🎬 Кино, книги, аниме", "#кино #фильмы #сериалы #рекомендациифильмов #обзорфильма #шоу #актёры #мультфильмы #аниме #книги #чтение #обзоркниг #movies #film #tvshows #series #netflix #movietok #anime #cinema #booktok #bookrecommendations"},
        {"⚽ Футбол и матчи", "#футбол #футболтикток #матч #гол #лигачемпионов #рпл #футболист #болельщик #футбольныемоменты #football #soccer #goals #championsleague #premierleague #messi #ronaldo #fifa #eafc #worldcup #fanzone #sportstiktok"},
        {"🎉 Праздники и события", "#деньрождения #деньрождения2026 #8марта #23февраля #деньвлюблённых #хэллоуин #пасха #выпускной #свадьба #подарок #сюрприз #вечеринка #birthday #valentine #halloween #wedding #graduation #party #surprise #celebration"},
        {"🌍 Global (EN)", "#foryou #fyp #viral #trending #tiktok #explorepage #fypage #viralvideo #trend #entertainment #content #creator #learnontiktok #duet #stitch #pov #storytime #relatable #aesthetic #lifestyle #daily #fun"},
    };
}
