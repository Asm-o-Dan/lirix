package com.lirix.app.translations

import com.lirix.app.translations.TranslationEngineTest.Companion.detector
import kotlin.test.*

class SongLanguageDetectorTest {
    private fun detect(text: String, target: String = "ru") = detector.detect(text.trimIndent().lines(), target)

    @Test fun songsInManyLanguagesAreRecognised() {
        val songs = mapOf(
            "en" to "The river keeps a lantern\nFor the ones who walk at night\nAnd nobody told the morning\nThat we had already gone",
            "es" to "El río guarda un farol\nPara quien camina de noche\nY nadie le dijo al alba\nQue ya nos habíamos ido",
            "fr" to "La rivière garde une lanterne\nPour ceux qui marchent la nuit\nEt personne n'a dit au matin\nQue nous étions déjà partis",
            "de" to "Der Fluss hält eine Laterne\nFür alle, die nachts noch gehen\nUnd niemand sagte dem Morgen\nDass wir schon lange fort sind",
            "pt" to "O rio guarda uma lanterna\nPara quem caminha de noite\nE ninguém contou à manhã\nQue nós já tínhamos ido embora",
            "it" to "Il fiume tiene una lanterna\nPer chi cammina di notte\nE nessuno ha detto al mattino\nChe eravamo già andati via",
            "pl" to "Rzeka trzyma latarnię\nDla tych, co chodzą nocą\nI nikt nie powiedział porankowi\nŻe już dawno odeszliśmy",
            "tr" to "Nehir bir fener tutar\nGece yürüyenler için\nVe kimse sabaha söylemedi\nBizim çoktan gittiğimizi",
            "uk" to "Ріка тримає ліхтар\nДля тих, хто ходить уночі\nІ ніхто не сказав світанку\nЩо ми вже давно пішли",
            "ja" to "川は灯りをともしている\n夜を歩く人のために\n誰も朝に言わなかった\nもう行ってしまったと",
            "ko" to "강은 등불을 들고 있네\n밤을 걷는 사람들을 위해\n아무도 아침에게 말하지 않았지\n우리는 이미 떠났다고",
            "zh" to "河流为夜行的人\n留着一盏灯\n没有人告诉清晨\n我们已经离开",
            "zh-Hant" to "河流為夜行的人\n留著一盞燈\n沒有人告訴清晨\n我們已經離開",
            "ar" to "النهر يحمل فانوسا\nلمن يمشي في الليل\nولم يخبر أحد الصباح\nأننا رحلنا منذ زمن",
            "ka" to "მდინარე ფარანს ინახავს\nმათთვის ვინც ღამით დადის\nარავინ უთხრა დილას\nრომ უკვე წავედით",
        )
        for ((language, text) in songs) assertEquals(language, detect(text)?.source, text)
        assertEquals("ru", detect("Река хранит фонарь\nДля тех, кто бродит по ночам\nНикто не сказал рассвету", "en")?.source)
    }

    @Test fun englishLinesDoNotHideTheLanguageOfTheSong() {
        val song = detect("""
            [Verse]
            Baby, dance with me tonight
            강은 등불을 들고 있네
            밤을 걷는 사람들을 위해

            I will never let you go
            Oh, my love is on the way
            아무도 아침에게 말하지 않았지
        """)!!
        assertEquals("ko", song.source)
        assertEquals(listOf(null, "en", "ko", "ko", null, "en", "en", "ko"), song.lines)
    }

    @Test fun linesAlreadyInTheTargetLanguageStay() {
        val text = "Ella camina por la ciudad de noche\nBuscando una canción que perdió\nI will be waiting for you in the morning light\nY nadie sabe dónde está"
        assertEquals(listOf("es", "es", null, "es"), detect(text, "en")!!.lines.map { it.takeIf { language -> language != "en" } })
        // The Russian verse needs nothing, the English chorus does.
        val mixed = detect("Река хранит фонарь для тех\nКто бродит по ночам один\nThe river keeps a lantern for the lonely\nAnd nobody told the morning we had gone")!!
        assertEquals("en", mixed.source)
        assertEquals(listOf(null, null, "en", "en"), mixed.lines.map { it.takeIf { language -> language != "ru" } })
    }

    @Test fun aSongInTheTargetLanguageIsLeftAlone() {
        val text = "Река хранит фонарь\nДля тех, кто бродит по ночам\nЛа-ла-ла\nOh yeah\nНикто не сказал рассвету\nЧто мы давно ушли\nИ лето на окне"
        assertEquals("ru", detect(text)!!.source)
    }

    @Test fun soundsWithoutWordsAreNotALanguage() {
        for (text in listOf("La la la\nLa la la la", "Oh oh oh\nNa na na", "[Instrumental]", "♪ ♪ ♪\n...", "", "123")) assertNull(detect(text), text)
    }

    @Test fun soundsDoNotDiluteAChorus() {
        assertEquals("ko", detect("La la la\n날아가 날아가\nLa la la\nFly away")?.source)
        assertEquals("ru", detect("Ла-ла-ла\nПолетели, полетели\nО-о-о", "en")?.source)
        val song = detect("Oh oh oh\nTe quiero, te quiero\nLa la la\nTe quiero, te quiero\nQuédate conmigo")!!
        assertEquals("es", song.source)
        assertEquals(listOf(null, "es", null, "es", "es"), song.lines)
    }

    @Test fun shortEnglishIsEnough() {
        for (text in listOf("Hold me tonight", "I miss you", "Fly high\nFly away", "Higher, higher\nTake me higher\nYeah yeah yeah")) assertEquals("en", detect(text)?.source, text)
        assertEquals("es", detect("Mi corazón\nNo me dejes")?.source)
    }

    @Test fun neighbouringLanguagesAreToldApart() {
        assertEquals("nb", detect("Jeg går alene gjennom byen i natt\nOg du er ikke her lenger\nSnøen faller stille over fjorden\nJeg håper at du kommer hjem")?.source)
        assertEquals("da", detect("Jeg går alene gennem byen i nat\nOg du er her ikke længere\nSneen falder stille over fjorden\nJeg håber at du kommer hjem")?.source)
        assertEquals("sv", detect("Jag går ensam genom staden i natt\nOch du är inte här längre\nSnön faller tyst över fjorden\nJag hoppas att du kommer hem")?.source)
        assertEquals("gl", detect("O río garda un farol\nPara quen camiña de noite\nE ninguén lle dixo á mañá\nQue xa marcharamos")?.source)
        assertEquals("sk", detect("Rieka drží lampáš\nPre tých, čo kráčajú nocou\nA nikto nepovedal ránu\nŽe sme už dávno preč")?.source)
    }

    /** No answer lets the user name the language; a wrong one would be translated into nonsense. */
    @Test fun wordsInForeignLettersAreNotTakenForAnotherLanguage() {
        for (text in listOf(
            "Reka hranit fonar\nDlya teh, kto brodit po nocham\nI nikto ne skazal rassvetu\nChto my davno ushli",
            "Yoru wo aruku hito no tame ni\nKawa wa akari wo tomoshite iru\nDare mo asa ni iwanakatta",
            "Gangeun deungbureul deulgo inne\nBameul geonneun saramdeureul wihae\nAmudo achimege malhaji anhatji",
            "Chand sitaare tere naam kiye\nRaat bhar jaagte rahe hum\nAankhon mein teri kho jaaun\nZindagi bhar saath nibhaun",
        )) assertNull(detect(text, "en"), text)
    }

    @Test fun capitalsAndShortSongsWork() {
        assertEquals("en", detect("NOBODY TOLD THE MORNING\nTHAT WE HAD ALREADY GONE\nHOLD THE WINDOW OPEN")?.source)
        assertEquals("ja", detect("夜を歩く人のために")?.source)
    }

    @Test fun aLanguageNamedByTheUserIsNotQuestioned() {
        assertEquals(listOf(null, "uk", null, "uk"), detector.assume(listOf("[Приспів]", "Ніч", "", "Hello"), "uk").lines)
    }
}
