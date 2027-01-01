package app.questhold

import android.app.Activity
import android.graphics.Bitmap
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*

private fun AccountModel.reportPlace()=when {
    panel || active.isEmpty() -> ReportPlace.OTHER
    detail=="board" -> ReportPlace.BOARD
    detail=="chat" -> ReportPlace.CHAT
    else -> ReportPlace.HOUSE
}

@Composable
internal fun FeedbackTile(pl:Boolean,modifier:Modifier=Modifier,click:()->Unit) {
    val c=MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().clip(menuShape).background(c.surfaceContainerHighest).clickable(role=Role.Button,onClick=click).padding(14.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Glyph("chat",26,c.quiet,true)
        Column(Modifier.weight(1f)) {
            RowName(if(pl)"Pomóż ulepszyć Ganek" else "Help improve Ganek")
            Detail(if(pl)"Zgłoś błąd lub zaproponuj pomysł" else "Report a bug or suggest an idea")
        }
        Glyph("right",18,c.quiet,true)
    }
}
internal fun AccountModel.openFeedback() { closePanel();feedback.open(reportPlace()) }

// Everything but the tile: it listens for screenshots and shows the open page.
@Composable
internal fun FeedbackLayer(vm:AccountModel,profile:Snapshot,pl:Boolean,tabs:Boolean) {
    fun t(p:String,e:String)=if(pl)p else e
    val f=vm.feedback
    val activity=LocalActivity.current
    val scope=rememberCoroutineScope()
    if(Build.VERSION.SDK_INT>=34 && activity!=null && f.offers)LifecycleStartEffect(activity) {
        val heard=Activity.ScreenCaptureCallback {
            if(f.page==null)scope.launch {
                val place=vm.reportPlace()
                val shot=activity.pictureOfScreen()
                if(shot!=null && f.page==null)f.offer(shot,place)
            }
        }
        activity.registerScreenCaptureCallback(activity.mainExecutor,heard)
        onStopOrDispose { activity.unregisterScreenCaptureCallback(heard) }
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if(uri!=null && activity!=null)scope.launch {
            val shot=withContext(Dispatchers.IO) { runCatching { activity.reportPicture(uri) }.getOrNull() }
            if(shot!=null)f.attach(shot) else f.problem=ReportProblem.PICTURE
        }
    }
    fun send() { vm.viewModelScope.launch { f.send(vm::sendReport) } }
    when(f.page) {
        ReportPage.OFFER -> Card(tabs,t("Zamknij","Close"),true,f::close) { Offer(f,pl) }
        ReportPage.TURNED_OFF -> Card(tabs,t("Zamknij","Close"),false,f::close) { FeedbackOfferDisabled(vm,profile,pl) }
        ReportPage.THANKS -> Card(tabs,t("Zamknij","Close"),true,f::close) { Thanks(f,pl) }
        ReportPage.CIRCLE -> CirclePage(f,pl,::send)
        ReportPage.FORM -> if(!f.sharing)FormSheet(f,pl,{picker.launch("image/*")},::send)
        null -> {}
    }
    if(f.page!=null && f.sharing)SharedSheet(pl) { f.sharing=false }
}
// A card at the bottom, above anything that was open during the screenshot. The screen behind it stays bright.
@Composable
private fun Card(tabs:Boolean,label:String,outside:Boolean,close:()->Unit,content:@Composable ColumnScope.()->Unit) {
    val c=MaterialTheme.colorScheme
    Dialog(close,DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)) {
        val window=(LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND) }
        Box(Modifier.fillMaxSize().then(if(outside)Modifier.clickable(null,null,onClickLabel=label,onClick=close) else Modifier)
            .windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp).padding(bottom=if(tabs)56.dp else 0.dp),contentAlignment=Alignment.BottomCenter) {
            Column(Modifier.widthIn(max=560.dp).fillMaxWidth().clip(cardShape).background(c.floating).border(1.dp,c.outlineVariant,cardShape)
                .pointerInput(Unit){}.padding(12.dp),content=content)
        }
    }
}

@Composable
private fun Thanks(f:Feedback,pl:Boolean) {
    val c=MaterialTheme.colorScheme
    LaunchedEffect(Unit) { delay(4000);if(f.page==ReportPage.THANKS)f.close() }
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants=true) { liveRegion=LiveRegionMode.Polite },verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Disc(42,c.primaryContainer){Glyph("check",20,c.primary,true)}
        Column(Modifier.weight(1f)) {
            RowName(if(pl)"Dziękujemy!" else "Thank you!")
            Detail(if(pl)"Zgłoszenie zostało wysłane." else "Your report was sent.")
        }
    }
}

@Composable
private fun Offer(f:Feedback,pl:Boolean) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        f.picture?.let { Image(it.asImageBitmap(),null,Modifier.size(58.dp,92.dp).clip(RoundedCornerShape(14.dp)),contentScale=ContentScale.Crop,alignment=Alignment.TopCenter) }
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                RowName(t("Wysłać ten ekran?","Send this screen?"),Modifier.weight(1f).semantics { heading() })
                RoundIcon("close",t("Zamknij","Close"),15,fill=Color.Transparent,click=f::close)
            }
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Action(t("Błąd","Bug"),"bug"){f.accept(false)}
                Action(t("Pomysł","Idea"),"bulb",weight=Weight.TONE){f.accept(true)}
            }
        }
    }
    HorizontalDivider(Modifier.padding(top=10.dp),color=c.outlineVariant)
    Action(t("Nie proponuj więcej","Don’t offer this again"),weight=Weight.PLAIN,modifier=Modifier.fillMaxWidth(),click=f::turnOff)
}

@Composable
private fun circleHint(idea:Boolean,pl:Boolean)=if(idea) { if(pl)"Zakreśl, czego dotyczy" else "Circle what it’s about" } else if(pl)"Zakreśl, co jest nie tak" else "Circle what’s wrong"
private fun reportHint(idea:Boolean,pl:Boolean)=if(idea) { if(pl)"Jaki masz pomysł?" else "What is your idea?" } else if(pl)"Co poszło nie tak?" else "What went wrong?"
@Composable
private fun Problem(f:Feedback,pl:Boolean) {
    val text=when(f.problem) {
        ReportProblem.SEND -> if(pl)"Nie wysłano. Twój opis nadal tu jest." else "Not sent. What you wrote is still here."
        ReportProblem.LIMIT -> if(pl)"Można wysłać 10 zgłoszeń dziennie. Twój opis nadal tu jest, spróbuj jutro." else "You can send 10 reports a day. What you wrote is still here, try tomorrow."
        ReportProblem.PICTURE -> if(pl)"Nie udało się otworzyć zdjęcia." else "Couldn’t open this picture."
        null -> return
    }
    Detail(text,Modifier.padding(horizontal=4.dp).semantics { liveRegion=LiveRegionMode.Polite },MaterialTheme.colorScheme.error)
}
@Composable
private fun SharedRow(pl:Boolean,click:()->Unit) {
    val c=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(rowShape).clickable(role=Role.Button,onClick=click).heightIn(min=48.dp).padding(horizontal=8.dp,vertical=6.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Glyph("info",20,c.quiet,true)
        Column(Modifier.weight(1f)) {
            Detail(if(pl)"Wysyła też logi i dane telefonu" else "Also sends app logs and phone details",color=c.onSurface)
            Note(if(pl)"Zobacz, co udostępniasz" else "See what is shared")
        }
        Glyph("right",16,c.onSurfaceVariant,true)
    }
}
// The picture with the line drawn on it.
@Composable
private fun Marked(f:Feedback,picture:Bitmap,modifier:Modifier) {
    val image=remember(picture) { picture.asImageBitmap() }
    Box(modifier) {
        Image(image,null,Modifier.fillMaxSize(),contentScale=ContentScale.FillBounds)
        Canvas(Modifier.fillMaxSize()) { if(f.circle.isNotEmpty())drawPath(f.circle.reportCirclePath(size.width,size.height),reportCircleColor,style=reportCircleStroke(size.width)) }
    }
}

@Composable
private fun CirclePage(f:Feedback,pl:Boolean,send:()->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    val picture=f.picture ?: return
    Dialog(f::close,DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)) {
        BoxWithConstraints(Modifier.fillMaxSize().background(c.surface).windowInsetsPadding(WindowInsets.safeDrawing)) {
            val most=maxHeight*(if(largeText()).4f else .6f)
            Column(Modifier.align(Alignment.TopCenter).widthIn(max=560.dp).fillMaxSize().padding(horizontal=12.dp).padding(bottom=12.dp),
                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    RoundIcon("close",t("Zamknij","Close"),17,click=f::close)
                    // Very large text would take the room of the picture.
                    val size=19*LocalDensity.current.fontScale.coerceAtMost(1.3f)
                    Text(circleHint(f.idea,pl),Modifier.weight(1f).semantics { heading() },fontSize=fixedText(size),lineHeight=fixedText(size*1.3f),fontWeight=FontWeight.Bold)
                    RoundIcon("bin",t("Usuń zdjęcie","Remove picture"),18,click=f::removePicture)
                }
                Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center) {
                    // A new line takes the place of the last one.
                    Marked(f,picture,Modifier.aspectRatio(picture.width/picture.height.toFloat(),true).clip(RoundedCornerShape(24.dp))
                        .semantics { contentDescription=t("Zdjęcie ekranu","Picture of the screen") }.pointerInput(picture) {
                            fun part(at:Offset)=Offset((at.x/size.width).coerceIn(0f,1f),(at.y/size.height).coerceIn(0f,1f))
                            detectDragGestures(onDragStart={ f.circle.clear();f.circle.add(part(it)) }) { change,_ -> change.consume();f.circle.add(part(change.position)) }
                        })
                }
                // Large text and the keyboard leave little room, so this part scrolls and the picture stays.
                Column(Modifier.fillMaxWidth().heightIn(max=most).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    HoldField(f.text,{f.text=it.limitText(REPORT_TEXT)},Modifier.fillMaxWidth(),maxLines=4){Text(reportHint(f.idea,pl))}
                    SharedRow(pl){f.sharing=true}
                    Problem(f,pl)
                    WideButton(t("Wyślij","Send"),f.ready,click=send)
                }
            }
        }
    }
}

@Composable
private fun FormSheet(f:Feedback,pl:Boolean,pick:()->Unit,send:()->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    Sheet(f::close) {
        Title(t("Pomóż ulepszyć Ganek","Help improve Ganek"),Modifier.padding(horizontal=4.dp).semantics { heading() })
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).selectableGroup(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            for((symbol,label,idea) in listOf(Triple("bug",t("Błąd","Bug"),false),Triple("bulb",t("Pomysł","Idea"),true))) {
                val on=f.idea==idea
                Column(Modifier.weight(1f).fillMaxHeight().heightIn(min=84.dp).clip(menuShape).selectable(on,role=Role.RadioButton){f.idea=idea}
                    .ringed(on,if(on)c.primaryContainer else c.raised,26.dp).padding(vertical=if(on)4.dp else 4.dp+RING+GAP),
                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp,Alignment.CenterVertically)) {
                    Glyph(symbol,26,if(on)c.primary else c.quiet,true)
                    RowName(label)
                }
            }
        }
        val stacked=largeText()
        ChoiceTrack(stacked) { part ->
            for(place in ReportPlace.values()) {
                val on=f.place==place
                val tap=part.clip(boxShape).selectable(on,role=Role.RadioButton){f.place=place}.ringed(on,if(on)c.primaryContainer else Color.Transparent,22.dp)
                    .padding(vertical=if(on)4.dp else 4.dp+RING+GAP)
                val ink=if(on)c.primary else c.quiet
                if(stacked)Row(tap.padding(horizontal=if(on)12.dp else 12.dp+RING+GAP),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Glyph(place.symbol,24,ink,true);Note(place.label(pl),color=c.onSurface,strong=on)
                } else Column(tap,horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(2.dp)) {
                    Glyph(place.symbol,21,ink,true);Note(place.label(pl),color=c.onSurface,strong=on,lines=1)
                }
            }
        }
        HoldField(f.text,{f.text=it.limitText(REPORT_TEXT)},Modifier.fillMaxWidth(),minLines=2,maxLines=6){Text(reportHint(f.idea,pl))}
        val picture=f.picture
        if(picture==null)Row(Modifier.fillMaxWidth().clip(boxShape).clickable(role=Role.Button,onClick=pick).dashed(c.outline,22.dp).heightIn(min=56.dp).padding(horizontal=16.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Glyph("photo",22,c.quiet,true);RowName(t("Dodaj zdjęcie","Add a picture"))
        } else Row(Modifier.fillMaxWidth().clip(boxShape).background(c.raised).clickable(role=Role.Button,onClick=f::mark).padding(8.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(52.dp,68.dp),contentAlignment=Alignment.Center) {
                Marked(f,picture,Modifier.aspectRatio(picture.width/picture.height.toFloat(),picture.height>picture.width).clip(RoundedCornerShape(8.dp)))
            }
            RowName(circleHint(f.idea,pl),Modifier.weight(1f))
            RoundIcon("close",t("Usuń zdjęcie","Remove picture"),16,fill=Color.Transparent,click=f::removePicture)
        }
        SharedRow(pl){f.sharing=true}
        Problem(f,pl)
        WideButton(t("Wyślij","Send"),f.ready,click=send)
        // Older phones cannot tell the app about a screenshot.
        if(Build.VERSION.SDK_INT>=34) {
            HorizontalDivider(color=c.outlineVariant)
            Toggle(t("Proponuj po zrzucie ekranu","Offer after a screenshot"),f.offers,modifier=Modifier.padding(horizontal=4.dp)){f.offers=it}
        }
    }
}

// Says what "reportBody" sends, so change both together.
@Composable
private fun SharedSheet(pl:Boolean,close:()->Unit) {
    fun t(p:String,e:String)=if(pl)p else e
    val c=MaterialTheme.colorScheme
    @Composable fun part(symbol:String,title:String,text:String)=Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
        Disc(42,c.raised){Glyph(symbol,20,c.quiet,true)}
        Column(Modifier.weight(1f)){RowName(title);Detail(text)}
    }
    Sheet(close) {
        Title(t("Co udostępniasz","What is shared"),Modifier.padding(horizontal=4.dp).semantics { heading() })
        part("squarePen",t("To, co napiszesz","What you write"),t("Z rodzajem i miejscem zgłoszenia, Twoim pseudonimem i identyfikatorem konta","With the kind and place of the report, your display name and account ID"))
        part("photo",t("Zdjęcie, jeśli je dodasz","The picture, if you add one"),t("Może pokazywać zadania, wiadomości i imiona","It may show quests, messages and names"))
        part("phone",t("Dane telefonu","Phone details"),t("Producent i model, wersja Androida i Ganku, język","Make and model, Android version, Ganek version, language"))
        part("file",t("Logi aplikacji","App logs"),t("Ostatnie błędy, awarie i nieudane połączenia, otwierane ekrany i godziny","Recent errors, crashes and failed requests, the screens you opened and the times"))
        Row(Modifier.fillMaxWidth().background(c.raised,rowShape).padding(14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Glyph("lock",22,c.primary,true)
            Column(Modifier.weight(1f)) {
                RowName(t("Nigdy w logach","Never in the logs"))
                Detail(t("Nazwy zadań, wiadomości, imiona, zdjęcia, klucze ani kody zaproszeń","Quest titles, messages, names, photos, keys or invite codes"))
            }
        }
        Detail(t("Zgłoszenie może przeczytać tylko twórca Ganku. Znika po 30 dniach.","Only the maker of Ganek can read the report. It is deleted after 30 days."),Modifier.padding(horizontal=4.dp))
        WideButton(t("Rozumiem","Got it"),click=close)
    }
}
