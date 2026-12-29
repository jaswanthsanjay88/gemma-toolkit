package com.gemmatoolkit.di

import com.gemmatoolkit.core.tool.GemmaTool
import com.gemmatoolkit.tools.classnotes.ClassNotesTool
import com.gemmatoolkit.tools.formhelper.FormHelperTool
import com.gemmatoolkit.tools.noticecalendar.NoticeCalendarTool
import com.gemmatoolkit.tools.redpen.RedPenTool
import com.gemmatoolkit.tools.scamcheck.ScamCheckTool
import com.gemmatoolkit.tools.see.SeeTool
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

@Module
@InstallIn(SingletonComponent::class)
abstract class ToolsModule {

    @Binds
    @IntoSet
    abstract fun bindRedPen(tool: RedPenTool): GemmaTool

    @Binds
    @IntoSet
    abstract fun bindSee(tool: SeeTool): GemmaTool

    @Binds
    @IntoSet
    abstract fun bindFormHelper(tool: FormHelperTool): GemmaTool

    @Binds
    @IntoSet
    abstract fun bindClassNotes(tool: ClassNotesTool): GemmaTool

    @Binds
    @IntoSet
    abstract fun bindNoticeCalendar(tool: NoticeCalendarTool): GemmaTool

    @Binds
    @IntoSet
    abstract fun bindScamCheck(tool: ScamCheckTool): GemmaTool
}
