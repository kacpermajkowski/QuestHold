package app.questhold

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

internal enum class QuestAudiencePage { CLOSED, MAIN, ROLES }

@Composable
internal fun RoleDot(color:Color?)=Dot(color ?: MaterialTheme.colorScheme.outline,11)

@Composable
private fun SheetMenu(open:Boolean,close:()->Unit,content:@Composable ColumnScope.()->Unit)=
    HoldMenu(open,close,Modifier.width(222.dp),DpOffset(0.dp,4.dp),content)
@Composable
private fun SheetRow(label:String,chosen:Boolean,mark:@Composable ()->Unit,end:String=if(chosen)"check" else "",detail:String="",
                     content:(@Composable ()->Unit)?=null,click:()->Unit) {
    val c=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal=7.dp).clip(fieldShape).background(if(chosen)c.outlineVariant else Color.Transparent)
        .clickable(role=Role.Button,onClick=click).semantics { selected=chosen;if(content!=null)contentDescription=label }.heightIn(min=46.dp).padding(horizontal=12.dp,vertical=6.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(11.dp)) {
        Box(Modifier.width(19.dp),contentAlignment=Alignment.Center){mark()}
        if(content!=null)Box(Modifier.weight(1f)){content()}
        else Text(label,Modifier.weight(1f),fontSize=15.sp,lineHeight=20.sp,fontWeight=if(chosen)FontWeight.Bold else FontWeight.Medium,maxLines=2,overflow=TextOverflow.Ellipsis)
        if(detail.isNotEmpty())Note(detail,Modifier.widthIn(max=76.dp),lines=1)
        if(end=="check")ChosenMark()
        else if(end.isNotEmpty())Glyph(end,17,c.onSurfaceVariant,true)
    }
}

@Composable
internal fun GiverMenu(
    scene: BoardScene,
    people: Map<String, String>,
    giver: String,
    open: Boolean,
    close: () -> Unit,
    choose: (String) -> Unit,
) {
    SheetMenu(open, close) {
        people.forEach { (id, name) ->
            val label = if (id == scene.me) scene.t("Ty", "You") else name
            SheetRow(label, id == giver, {
                PersonMark(scene, id, RoundedCornerShape(8.dp), DpSize(26.dp, 26.dp), 13f, Modifier.requiredSize(26.dp))
            }) { choose(id) }
        }
    }
}

// Me and the other person who sees a private quest. Whoever shows it describes it for a screen reader.
@Composable
private fun SeenByPair(scene:BoardScene,other:String,size:Int,modifier:Modifier=Modifier) {
    Column(modifier.clearAndSetSemantics {},verticalArrangement=Arrangement.spacedBy(3.dp)) {
        for((person,label) in listOf(scene.me to scene.t("Ty i","You and"),other to scene.name(other)))
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                PersonMark(scene,person,RoundedCornerShape(5.dp),DpSize(17.dp,17.dp),10.5f)
                Text(label,fontSize=size.sp,lineHeight=(size+4).sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
    }
}

// Who sees the entry: the current choice, and its menu underneath. The roles are its second page.
@Composable
internal fun EntryDraft.SeenBy(scene:BoardScene,audience:EntryAudience,pl:Boolean,usable:Boolean,page:QuestAudiencePage,turn:(QuestAudiencePage)->Unit) {
    val c=MaterialTheme.colorScheme
    fun t(p:String,e:String)=if(pl)p else e
    val everyone=t("Wszyscy","Everyone")
    val other=audience.privateWith(scene.me,giver,target)
    val private=if(other!=null)t("Ty i ","You and ")+scene.name(other) else t("Prywatne","Private")
    val now=when(visibility){"all"->everyone;"private"->private;else->audience.roles[role] ?: t("Wybierz rolę","Choose a role")}
    // A long name gives way to the title of the form.
    val pairWidth=if(LocalConfiguration.current.screenWidthDp>=400)(if(largeText())136.dp else 118.dp) else if(!largeText())88.dp else if(pl)100.dp else 134.dp
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        if(!largeText() && !narrowScreen())Note(t("Widzi","Seen by"))
        Box {
            Box(Modifier.heightIn(min=48.dp).clip(CircleShape).clickable(enabled=usable,role=Role.DropdownList){turn(QuestAudiencePage.MAIN)}
                .semantics { contentDescription=t("Widzi: ","Seen by: ")+now },contentAlignment=Alignment.Center) {
                if(visibility=="private" && other!=null)SeenByPair(scene,other,14,
                    Modifier.background(BoardColors.high,RoundedCornerShape(19.dp)).padding(horizontal=12.dp,vertical=5.dp).widthIn(max=pairWidth))
                else Row(Modifier.heightIn(min=38.dp).background(BoardColors.high,CircleShape).padding(horizontal=12.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    if(visibility=="role")RoleDot(audience.colors[role]) else Glyph(if(visibility=="private")"lock" else "people",17,c.primary,true)
                    Text(now,Modifier.widthIn(max=118.dp),fontSize=14.sp,lineHeight=18.sp,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
            }
            SheetMenu(page!=QuestAudiencePage.CLOSED,{turn(QuestAudiencePage.CLOSED)}) {
                if(page==QuestAudiencePage.ROLES) {
                    SheetRow(t("Rola","Role"),false,{Glyph("left",17,c.onSurfaceVariant,true)}){turn(QuestAudiencePage.MAIN)}
                    HorizontalDivider(Modifier.padding(horizontal=13.dp,vertical=5.dp),color=c.outlineVariant)
                    for((id,name) in audience.roles)SheetRow(name,visibility=="role" && role==id,{RoleDot(audience.colors[id])}){visibility="role";role=id;turn(QuestAudiencePage.CLOSED)}
                } else {
                    SheetRow(everyone,visibility=="all",{Glyph("people",19,if(visibility=="all")c.primary else c.onSurfaceVariant,true)}){visibility="all";turn(QuestAudiencePage.CLOSED)}
                    SheetRow(private,visibility=="private",{Glyph("lock",19,if(visibility=="private")c.primary else c.onSurfaceVariant,true)},
                        content=if(other!=null)({SeenByPair(scene,other,15)}) else null){visibility="private";turn(QuestAudiencePage.CLOSED)}
                    if(audience.roles.isNotEmpty())SheetRow(t("Rola","Role"),visibility=="role",{Glyph("shield",19,if(visibility=="role")c.primary else c.onSurfaceVariant,true)},"right",
                        if(visibility=="role")audience.roles[role].orEmpty() else ""){turn(QuestAudiencePage.ROLES)}
                }
            }
        }
    }
}

@Composable
internal fun PersonTray(scene:BoardScene,ids:List<String>,chosen:String?,choose:(String)->Unit) {
    val c=MaterialTheme.colorScheme
    val pl=scene.pl
    var query by remember { mutableStateOf("") }
    val all=ids
    if(all.size>16)SearchField(query,if(pl)"Szukaj" else "Search",pl,Modifier.fillMaxWidth().padding(vertical=4.dp),c.surface){query=it}
    // A large Hold shows the first people, and the search finds the rest.
    val ids=if(all.size<=16)all else matchingChoices(all.associateWith(scene::you),chosen.orEmpty(),query).take(48)
    if(ids.isEmpty())Text(if(pl)"Brak wyników" else "No matches",Modifier.padding(vertical=16.dp),color=c.onSurfaceVariant)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top=4.dp)) {
        val columns=(maxWidth/(if(largeText())96.dp else 62.dp)).toInt().coerceIn(1,maxOf(1,minOf(ids.size,8)))
        Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
            for(line in ids.chunked(columns))Row {
                for(id in line)Column(Modifier.weight(1f).clip(fieldShape).clickable(role=Role.Button){choose(id)}
                    .semantics(mergeDescendants=true) { selected=id==chosen }.padding(vertical=4.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    val on=id==chosen
                    Box(Modifier.then(if(on)Modifier.border(RING,c.primary,RoundedCornerShape(19.dp)) else Modifier).padding(RING+GAP)){PersonMark(scene,id,RoundedCornerShape(14.dp),DpSize(46.dp,46.dp),20f)}
                    if(id.isEmpty())FitText(scene.you(id),13.sp,fixedText(11f),17.sp,if(on)FontWeight.Bold else FontWeight.Medium,if(on)c.onSurface else c.onSurfaceVariant)
                    else Text(scene.you(id),fontSize=13.sp,lineHeight=17.sp,maxLines=1,overflow=TextOverflow.Ellipsis,color=if(on)c.onSurface else c.onSurfaceVariant,fontWeight=if(on)FontWeight.Bold else FontWeight.Medium)
                }
                repeat(columns-line.size){Spacer(Modifier.weight(1f))}
            }
        }
    }
}
